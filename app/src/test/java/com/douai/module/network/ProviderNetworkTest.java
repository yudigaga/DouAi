package com.douai.module.network;

import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;

import com.douai.module.BuildConfig;
import com.douai.module.scan.HostAdaptation;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowBinder;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class ProviderNetworkTest {
    @After public void clearHost() {
        ReflectionHelpers.setStaticField(ProviderNetwork.class, "host", false);
        ReflectionHelpers.setStaticField(ProviderNetwork.class, "application", null);
    }

    @Test public void standAloneAlreadyUsesOwnUidAndUninitializedHostCannotOpenDirectly() throws Exception {
        assertThrows(IOException.class, () -> ProviderNetwork.open(new URL("file:///example")));
        URL url = new URL("https://example.test/");
        assertFalse(ProviderNetwork.open(url) instanceof ProviderConnection);
        ProviderNetwork.markHost();
        HttpURLConnection waiting = ProviderNetwork.open(url);
        assertTrue(waiting instanceof ProviderConnection);
        assertThrows(IOException.class, waiting::getResponseCode);
        assertThrows(IllegalArgumentException.class, () -> ProviderNetwork.attachHost(RuntimeEnvironment.getApplication()));
    }

    @Test public void bindingFailureNeverContactsProviderAndIntentContainsNoCredentials() throws Exception {
        Host host = new Host(false);
        ProviderNetwork.markHost();
        ProviderNetwork.attachHost(host);
        try (MockWebServer origin = new MockWebServer()) {
            origin.enqueue(new MockResponse().setBody("direct"));
            HttpURLConnection request = ProviderNetwork.open(origin.url("/secret").url());
            request.setRequestProperty("Authorization", "Bearer fixture");
            FutureTask<Integer> test = run(request);
            ExecutionException failure = assertThrows(ExecutionException.class, () -> test.get(3, TimeUnit.SECONDS));
            assertTrue(failure.getCause() instanceof IOException);
            request.disconnect();
            assertEquals(0, origin.getRequestCount());
            assertEquals(new ComponentName(BuildConfig.APPLICATION_ID, ProviderNetworkService.class.getName()),
                    host.intent.getComponent());
            assertNull(host.intent.getExtras());
            assertNull(host.intent.getData());
            assertEquals(1, host.releases);
        }
    }

    @Test public void cancelledBindingStopsWaitingAndUnbindsOnce() throws Exception {
        Host host = new Host(true);
        ProviderNetwork.markHost();
        ProviderNetwork.attachHost(host);
        HttpURLConnection request = ProviderNetwork.open(new URL("https://example.test/"));
        FutureTask<Integer> test = run(request);
        assertTrue(host.started.await(3, TimeUnit.SECONDS));
        request.disconnect();
        request.disconnect();
        ExecutionException failure = assertThrows(ExecutionException.class, () -> test.get(2, TimeUnit.SECONDS));
        assertTrue(failure.getCause() instanceof IOException);
        assertEquals(1, host.releases);
    }

    @Test public void deniedBindingReleasesTheDispatcher() throws Exception {
        Host host = new Host(false) {
            @Override public boolean bindService(Intent intent, ServiceConnection connection, int flags) {
                throw new SecurityException();
            }
        };
        ProviderNetwork.markHost();
        ProviderNetwork.attachHost(host);
        HttpURLConnection request = ProviderNetwork.open(new URL("https://example.test/"));
        ExecutionException failure = assertThrows(ExecutionException.class, () -> run(request).get(3, TimeUnit.SECONDS));
        assertTrue(failure.getCause() instanceof IOException);
        request.disconnect();
        assertEquals(1, host.releases);
    }

    @Test public void binderChecksTheActualCallingUidOnEveryOperation() throws Exception {
        ProviderNetworkService service = Robolectric.buildService(ProviderNetworkService.class).create().get();
        ShadowPackageManager packages = Shadow.extract(service.getPackageManager());
        packages.setPackagesForUid(10142, HostAdaptation.TARGET_PACKAGE);
        IBinder endpoint = service.onBind(new Intent());
        try {
            ShadowBinder.setCallingUid(10143);
            for (int operation : new int[]{ProviderNetwork.HTTP, ProviderNetwork.SKILL, ProviderNetwork.CANCEL,
                    ProviderNetwork.REPORT_HTTP}) {
                assertThrows(SecurityException.class, () -> transact(endpoint, operation));
            }
            ShadowBinder.setCallingUid(10142);
            transact(endpoint, ProviderNetwork.CANCEL);
        } finally {
            service.onDestroy();
        }
    }

    private static void transact(IBinder endpoint, int operation) throws Exception {
        Parcel request = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            request.writeInterfaceToken(ProviderNetwork.DESCRIPTOR);
            request.writeStrongBinder(new Binder());
            assertTrue(endpoint.transact(operation, request, reply, 0));
            if (reply.dataSize() > 0) reply.readException();
        } finally {
            request.recycle();
            reply.recycle();
        }
    }

    private static FutureTask<Integer> run(HttpURLConnection request) {
        FutureTask<Integer> test = new FutureTask<>(request::getResponseCode);
        new Thread(test).start();
        return test;
    }

    private static class Host extends ContextWrapper {
        final CountDownLatch started = new CountDownLatch(1);
        final boolean accepted;
        Intent intent;
        int releases;

        Host(boolean accepted) {
            super(RuntimeEnvironment.getApplication());
            this.accepted = accepted;
        }

        @Override public Context getApplicationContext() { return this; }
        @Override public String getPackageName() { return HostAdaptation.TARGET_PACKAGE; }
        @Override public boolean bindService(Intent intent, ServiceConnection connection, int flags) {
            this.intent = intent;
            started.countDown();
            return accepted;
        }
        @Override public void unbindService(ServiceConnection connection) { releases++; }
    }
}
