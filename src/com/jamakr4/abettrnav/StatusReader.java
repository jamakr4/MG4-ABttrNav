package com.jamakr4.abettrnav;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.IBinder;
import android.os.Parcel;

/** Reads the values for the status card. A failed read only hides that one value. */
final class StatusReader {
    private static final String AIR_CONDITION = "com.saicmotor.sdk.vehiclesettings.IAirConditionService";
    private static final int GET_OUTSIDE_TEMPERATURE = 88;
    private static final String HARDWARE = "com.saicmotor.sdk.engmode.ISystemHardwareManager";
    private static final int GET_MOBILE_NETWORK = 3;
    private static final int[] SIGNAL_STEPS = {0, 3, 5, 8, 12};

    private final Context context;
    private final SaicService vehicle;
    private final SaicService engineering;

    StatusReader(Context context) {
        this.context = context.getApplicationContext();
        vehicle = new SaicService(context,
                "com.saicmotor.service.vehicle", "com.saicmotor.service.vehicle.VehicleService");
        engineering = new SaicService(context,
                "com.saicmotor.service.engmode", "com.saicmotor.service.engmode.EngineeringModeService");
    }

    void bind() {
        vehicle.bind();
        engineering.bind();
    }

    void unbind() {
        vehicle.unbind();
        engineering.unbind();
    }

    /** Worker thread. */
    Status read() {
        Status status = new Status();
        try {
            readTemperature(status);
        } catch (Exception ignored) {
            // Keep the value hidden.
        }
        try {
            readMobile(status);
        } catch (Exception ignored) {
            // Keep the value hidden.
        }
        try {
            readBluetooth(status);
        } catch (Exception ignored) {
            // Keep the value hidden.
        }
        try {
            readWifi(status);
        } catch (Exception ignored) {
            // Keep the value hidden.
        }
        return status;
    }

    private void readTemperature(Status status) throws Exception {
        IBinder hub = vehicle.binder();
        if (hub == null) return;
        IBinder climate = SaicService.subService(
                hub, "com.saicmotor.sdk.vehiclesettings.IHubService", "aircondition");
        if (climate == null) return;
        Parcel reply = SaicService.call(climate, AIR_CONDITION, GET_OUTSIDE_TEMPERATURE, null);
        try {
            float value = reply.readFloat();
            // The car reports -10000 or about -40 when it has no reading.
            if (value > -39.5f && value < 100f) status.temperature = value;
        } finally {
            reply.recycle();
        }
    }

    private void readMobile(Status status) throws Exception {
        IBinder hub = engineering.binder();
        if (hub == null) return;
        IBinder hardware = SaicService.subService(
                hub, "com.saicmotor.sdk.engmode.IEngineeringMode", "system_hardware");
        if (hardware == null) return;
        Parcel reply = SaicService.call(hardware, HARDWARE, GET_MOBILE_NETWORK, null);
        try {
            if (reply.readInt() == 0) return;
            reply.readString(); // operator
            int standard = reply.readInt();
            String strength = reply.readString();
            reply.readInt(); // area code
            reply.readString(); // subscriber id, not used
            reply.readInt(); // roaming
            int modem = reply.readInt();
            status.signal = 0;
            if (modem <= 0 || strength == null) return;
            int value = Integer.parseInt(strength.trim());
            String network = networkName(standard);
            if (value == 99 || network == null) return;
            status.network = network;
            for (int i = 0; i < SIGNAL_STEPS.length; i++) {
                if (value >= SIGNAL_STEPS[i]) status.signal = i;
            }
        } finally {
            reply.recycle();
        }
    }

    private static String networkName(int standard) {
        switch (standard) {
            case 1:
            case 3:
                return "2G";
            case 2:
            case 4:
            case 5:
                return "3G";
            case 6:
                return "4G";
            default:
                return null;
        }
    }

    private void readBluetooth(Status status) {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null || !adapter.isEnabled()) return;
        status.bluetooth = isConnected(adapter, BluetoothProfile.HEADSET)
                || isConnected(adapter, BluetoothProfile.A2DP);
    }

    private static boolean isConnected(BluetoothAdapter adapter, int profile) {
        return adapter.getProfileConnectionState(profile) == BluetoothProfile.STATE_CONNECTED;
    }

    private void readWifi(Status status) {
        ConnectivityManager manager =
                (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        Network network = manager.getActiveNetwork();
        NetworkCapabilities capabilities = network == null ? null : manager.getNetworkCapabilities(network);
        status.wifi = capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
    }

    /** One set of readings. Missing values stay at their defaults and are not drawn. */
    static final class Status {
        float temperature = Float.NaN;
        boolean bluetooth;
        boolean wifi;
        String network;
        /** Bars from 0 to 4, or -1 if unknown. */
        int signal = -1;
    }
}
