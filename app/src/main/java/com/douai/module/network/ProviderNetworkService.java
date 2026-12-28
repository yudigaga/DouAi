package com.douai.module.network;

import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.Parcelable;
import android.os.RemoteException;

import com.douai.module.ai.skills.SkillNetwork;
import com.douai.module.scan.HostAdaptation;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Bound for the lifetime of active requests. The intent never carries API data. */
public final class ProviderNetworkService extends Service {
    private final ConcurrentHashMap<IBinder, Session> active = new ConcurrentHashMap<>();
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(0, 16, 30, TimeUnit.SECONDS,
            new SynchronousQueue<>(), task -> new Thread(task, "DouAi-provider"));

    private final Binder endpoint = new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code < ProviderNetwork.HTTP || code > ProviderNetwork.REPORT_HTTP) {
                return super.onTransact(code, data, reply, flags);
            }
            checkHost(Binder.getCallingUid());
            data.enforceInterface(ProviderNetwork.DESCRIPTOR);
            IBinder token = data.readStrongBinder();
            if (token == null) throw new IllegalArgumentException();
            if (code == ProviderNetwork.CANCEL) {
                Session request = active.get(token);
                if (request != null) request.cancel();
                return true;
            }
            if (reply == null) return false;
            try {
                ParcelFileDescriptor[] pair = ParcelFileDescriptor.createSocketPair();
                try (ParcelFileDescriptor client = pair[0]) {
                    Session request = new Session(token, pair[1], code);
                    try {
                        request.register();
                        workers.execute(request.work);
                        reply.writeNoException();
                        client.writeToParcel(reply, Parcelable.PARCELABLE_WRITE_RETURN_VALUE);
                    } catch (RejectedExecutionException busy) {
                        request.cancel();
                        return false;
                    } catch (RemoteException | RuntimeException failed) {
                        request.cancel();
                        throw failed;
                    }
                }
                return true;
            } catch (IOException unavailable) {
                return false;
            }
        }
    };

    @Override public IBinder onBind(Intent intent) { return endpoint; }

    private void checkHost(int uid) {
        try {
            if (uid == getPackageManager().getPackageUid(HostAdaptation.TARGET_PACKAGE, 0)) return;
        } catch (PackageManager.NameNotFoundException absent) {
            throw new SecurityException("Douyin unavailable");
        }
        throw new SecurityException("Invalid caller");
    }

    @Override public void onDestroy() {
        workers.shutdown();
        for (Session session : active.values()) session.cancel();
        super.onDestroy();
    }

    private final class Session implements IBinder.DeathRecipient {
        final IBinder token;
        final ParcelFileDescriptor socket;
        final ProviderHttp http;
        final FutureTask<Void> work;
        private boolean linked;
        private boolean finished;

        private final int sessionSeconds;

        Session(IBinder token, ParcelFileDescriptor socket, int code) {
            this.token = token;
            this.socket = socket;
            http = code == ProviderNetwork.SKILL ? null : new ProviderHttp(code == ProviderNetwork.REPORT_HTTP);
            // The service watchdog outlives the caller's maximum report deadline by 30 seconds.
            sessionSeconds = code == ProviderNetwork.REPORT_HTTP ? ProviderHttp.MAX_REPORT_SECONDS + 30 : http == null ? 65 : 150;
            work = new FutureTask<>(() -> {
                serve();
                return null;
            });
        }

        synchronized void register() throws RemoteException {
            if (active.putIfAbsent(token, this) != null) throw new IllegalStateException();
            token.linkToDeath(this, 0);
            linked = true;
        }

        void serve() {
            ScheduledFuture<?> timeout = ProviderNetwork.Timer.CLOCK.schedule(this::cancel,
                    sessionSeconds, TimeUnit.SECONDS);
            try {
                DataInputStream input = new DataInputStream(new BufferedInputStream(
                        new FileInputStream(socket.getFileDescriptor())));
                DataOutputStream output = new DataOutputStream(new BufferedOutputStream(
                        new FileOutputStream(socket.getFileDescriptor())));
                if (http != null) http.serve(input, output);
                else SkillNetwork.serve(input, output);
            } catch (IOException disconnected) {
                // The caller can stop at any frame, e.g. when a streaming response is complete.
            } finally {
                timeout.cancel(false);
                finish(false);
            }
        }

        @Override public void binderDied() { cancel(); }

        void cancel() {
            finish(true);
            work.cancel(true);
            if (http != null) http.cancel();
        }

        private synchronized void finish(boolean abort) {
            if (finished) return;
            finished = true;
            active.remove(token, this);
            if (linked) token.unlinkToDeath(this, 0);
            ProviderNetwork.closeSocket(socket, abort);
        }
    }
}
