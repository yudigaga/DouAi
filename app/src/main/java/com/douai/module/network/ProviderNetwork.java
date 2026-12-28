package com.douai.module.network;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

import com.douai.module.BuildConfig;
import com.douai.module.scan.HostAdaptation;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Only outbound provider requests cross into the module's application UID. */
public final class ProviderNetwork {
    static final String DESCRIPTOR = BuildConfig.APPLICATION_ID + ".provider.v1";
    static final int HTTP = IBinder.FIRST_CALL_TRANSACTION;
    static final int SKILL = HTTP + 1;
    static final int CANCEL = HTTP + 2;
    static final int REPORT_HTTP = HTTP + 3;
    private static final String UNAVAILABLE = "无法连接 DouAi 网络服务，请检查应用是否可运行";
    private static volatile boolean host;
    private static volatile Context application;

    private ProviderNetwork() {}

    public static void markHost() { host = true; }
    public static boolean isHost() { return host; }

    public static void attachHost(Context context) {
        if (!HostAdaptation.TARGET_PACKAGE.equals(context.getPackageName())) throw new IllegalArgumentException();
        application = context.getApplicationContext();
    }

    public static HttpURLConnection open(URL url) throws IOException {
        return open(url, HTTP);
    }

    public static HttpURLConnection openReport(URL url) throws IOException {
        return open(url, REPORT_HTTP);
    }

    private static HttpURLConnection open(URL url, int kind) throws IOException {
        if (!url.getProtocol().equals("https") && !url.getProtocol().equals("http")) {
            throw new IOException("仅支持 HTTP 和 HTTPS");
        }
        if (!host) return (HttpURLConnection) url.openConnection();
        return new ProviderConnection(url, new Channel(kind));
    }

    public static Channel openSkill(long deadlineNanos) throws IOException {
        Channel channel = new Channel(SKILL);
        channel.bind(deadlineNanos);
        return channel;
    }

    static void closeSocket(ParcelFileDescriptor socket, boolean abort) {
        // Closing a descriptor alone need not interrupt a read in another thread.
        if (abort) {
            try { Os.shutdown(socket.getFileDescriptor(), OsConstants.SHUT_RDWR); }
            catch (ErrnoException failure) {
                if (failure.errno != OsConstants.ENOTCONN) android.util.Log.w("DouAi", "Provider shutdown failed");
            }
        }
        try { socket.close(); }
        catch (IOException failure) { android.util.Log.w("DouAi", "Provider channel close failed"); }
    }

    static final class Timer {
        static final ScheduledThreadPoolExecutor CLOCK = new ScheduledThreadPoolExecutor(1, task -> {
            Thread thread = new Thread(task, "DouAi-network-timeout");
            thread.setDaemon(true);
            return thread;
        });

        static { CLOCK.setRemoveOnCancelPolicy(true); }
    }

    public static final class Channel implements ServiceConnection, Closeable, ProviderConnection.Pipe {
        private final CountDownLatch ready = new CountDownLatch(1);
        private final IBinder token = new Binder();
        private final Context context = application;
        private volatile IBinder service;
        private volatile boolean closed;
        private boolean bound;
        private ParcelFileDescriptor socket;
        private DataInputStream input;
        private DataOutputStream output;
        private ScheduledFuture<?> watchdog;

        private final int kind;
        private Channel(int kind) { this.kind = kind; }

        @Override public void connect(int timeoutMs) throws IOException {
            bind(System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs));
        }

        private void bind(long deadlineNanos) throws IOException {
            if (context == null || Looper.myLooper() == Looper.getMainLooper()) throw new IOException(UNAVAILABLE);
            Intent intent = new Intent().setClassName(BuildConfig.APPLICATION_ID, ProviderNetworkService.class.getName());
            boolean success = false;
            try {
                synchronized (this) {
                    if (closed) throw new InterruptedIOException();
                    // Android registers the dispatcher even on denial or SecurityException.
                    bound = true;
                    if (!context.bindService(intent, this, Context.BIND_AUTO_CREATE)) throw new IOException(UNAVAILABLE);
                }
                long wait = Math.min(deadlineNanos - System.nanoTime(), TimeUnit.SECONDS.toNanos(8));
                if (wait <= 0 || !ready.await(wait, TimeUnit.NANOSECONDS)) throw new SocketTimeoutException(UNAVAILABLE);
                IBinder remote = service;
                if (closed || remote == null) throw new IOException(UNAVAILABLE);
                start(remote, kind);
                synchronized (this) {
                    if (closed) throw new InterruptedIOException();
                    if (kind == SKILL) {
                        Thread owner = Thread.currentThread();
                        watchdog = Timer.CLOCK.scheduleWithFixedDelay(() -> {
                            if (owner.isInterrupted() || System.nanoTime() >= deadlineNanos) close();
                        }, 25, 25, TimeUnit.MILLISECONDS);
                    }
                    success = true;
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException();
            } catch (RemoteException | RuntimeException unavailable) {
                throw new IOException(UNAVAILABLE);
            } finally {
                if (!success) close();
            }
        }

        private void start(IBinder remote, int kind) throws RemoteException, IOException {
            Parcel request = Parcel.obtain();
            Parcel response = Parcel.obtain();
            try {
                request.writeInterfaceToken(DESCRIPTOR);
                request.writeStrongBinder(token);
                if (!remote.transact(kind, request, response, 0)) throw new IOException(UNAVAILABLE);
                response.readException();
                ParcelFileDescriptor end = ParcelFileDescriptor.CREATOR.createFromParcel(response);
                synchronized (this) {
                    if (closed) {
                        end.close();
                        cancel(remote);
                        throw new InterruptedIOException();
                    }
                    socket = end;
                    input = new DataInputStream(new BufferedInputStream(new FileInputStream(end.getFileDescriptor())));
                    output = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(end.getFileDescriptor())));
                }
            } finally {
                request.recycle();
                response.recycle();
            }
        }

        @Override public DataInputStream input() { return input; }
        @Override public DataOutputStream output() { return output; }

        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            service = binder;
            ready.countDown();
        }

        @Override public void onServiceDisconnected(ComponentName name) { close(); }
        @Override public void onBindingDied(ComponentName name) { close(); }
        @Override public void onNullBinding(ComponentName name) { close(); }

        private void cancel(IBinder remote) {
            Parcel request = Parcel.obtain();
            try {
                request.writeInterfaceToken(DESCRIPTOR);
                request.writeStrongBinder(token);
                remote.transact(CANCEL, request, null, IBinder.FLAG_ONEWAY);
            } catch (RemoteException disconnected) {
                // A dead service has already released its sockets.
            } finally {
                request.recycle();
            }
        }

        @Override public void close() {
            synchronized (this) {
                if (closed) return;
                closed = true;
                ready.countDown();
                if (watchdog != null) watchdog.cancel(false);
            }
            if (socket != null) {
                closeSocket(socket, true);
                cancel(service);
            }
            if (bound) context.unbindService(this);
        }
    }
}
