package com.jamakr4.abettrnav;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;

/**
 * Connection to one exported SAIC service. Same contracts as in MG4-ABttrLnchr.
 * bind() and unbind() run on the main thread, reads run on the worker thread.
 */
final class SaicService implements ServiceConnection {
    private static final long RETRY_MS = 30_000;
    private static final long QUICK_DEATH_MS = 6_000;
    private static final int MAX_QUICK_DEATHS = 3;

    private final Context context;
    private final Intent intent;
    private volatile IBinder binder;
    private boolean bound;
    private long lastAttempt = -RETRY_MS;
    private long connectedAt;
    private int quickDeaths;

    SaicService(Context context, String packageName, String className) {
        this.context = context.getApplicationContext();
        intent = new Intent(className).setComponent(new ComponentName(packageName, className));
    }

    void bind() {
        long now = SystemClock.elapsedRealtime();
        if (bound || quickDeaths >= MAX_QUICK_DEATHS || now - lastAttempt < RETRY_MS) return;
        lastAttempt = now;
        try {
            bound = context.bindService(intent, this, Context.BIND_AUTO_CREATE);
            if (!bound) context.unbindService(this);
        } catch (RuntimeException ignored) {
            // The service is missing or access is denied. Try again later.
        }
    }

    void unbind() {
        binder = null;
        if (!bound) return;
        bound = false;
        lastAttempt = -RETRY_MS;
        try {
            context.unbindService(this);
        } catch (RuntimeException ignored) {
            // Already gone.
        }
    }

    IBinder binder() {
        IBinder current = binder;
        return current != null && current.isBinderAlive() ? current : null;
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder service) {
        connectedAt = SystemClock.elapsedRealtime();
        binder = service;
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        binder = null;
        if (SystemClock.elapsedRealtime() - connectedAt > QUICK_DEATH_MS) {
            quickDeaths = 0;
        } else if (++quickDeaths >= MAX_QUICK_DEATHS) {
            // Do not keep restarting a car service that crashes right after connecting.
            unbind();
        }
    }

    /** Sends one AIDL call. The caller must recycle the reply. */
    static Parcel call(IBinder target, String descriptor, int code, String argument) throws Exception {
        if (!descriptor.equals(target.getInterfaceDescriptor())) {
            throw new IllegalStateException("Unexpected interface");
        }
        Parcel request = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        boolean ok = false;
        try {
            request.writeInterfaceToken(descriptor);
            if (argument != null) request.writeString(argument);
            if (!target.transact(code, request, reply, 0)) throw new IllegalStateException("Unsupported call");
            reply.readException();
            ok = true;
            return reply;
        } finally {
            request.recycle();
            if (!ok) reply.recycle();
        }
    }

    static IBinder subService(IBinder hub, String descriptor, String name) throws Exception {
        Parcel reply = call(hub, descriptor, 1, name);
        try {
            return reply.readStrongBinder();
        } finally {
            reply.recycle();
        }
    }
}
