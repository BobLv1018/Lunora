package com.lladlam.melox.miplay;

import android.content.Context;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Parcel fixtures recovered from the installed Xiaomi client's Stub and Parcelable layouts. */
public final class MiPlayWireRegression {
    private interface Writer { void write(Parcel data); }
    private static void callback(IBinder binder, int code, Writer writer) throws Exception {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(MiPlayTransport.CALLBACK); writer.write(data);
            if (!binder.transact(code, data, reply, 0)) throw new AssertionError("callback rejected");
            reply.readException();
        } finally { data.recycle(); reply.recycle(); }
    }
    private static void verifySnapshot(boolean controlCenter) {
        Parcel snapshot = Parcel.obtain();
        try {
            snapshot.writeInt(3);
            snapshot.writeInt(0);
            for (String id : new String[]{"a", "b"}) {
                snapshot.writeInt(1);
                snapshot.writeString(id);
                snapshot.writeString("");
                snapshot.writeInt(0);
                for (String field : new String[]{null, null, null, "room", null, "model", "speaker-" + id, null, null, null})
                    snapshot.writeString(field);
                if (controlCenter) {
                    snapshot.writeInt(1);
                    snapshot.writeFloat(0f); snapshot.writeFloat(0f);
                    snapshot.writeInt(0);
                    snapshot.writeString("group"); snapshot.writeInt(1);
                    snapshot.writeString("address"); snapshot.writeInt(0); snapshot.writeInt(0);
                    snapshot.writeString("hash"); snapshot.writeString("ip"); snapshot.writeInt(0);
                    for (String field : new String[]{null, id, null, "version", "model", "mp"})
                        snapshot.writeString(field);
                    snapshot.writeInt(2);
                    for (String field : new String[]{null, "video", "wlan", null})
                        snapshot.writeString(field);
                } else {
                    for (int n = 0; n < 6; n++) snapshot.writeInt(0);
                }
            }
            snapshot.setDataPosition(0);
            StringBuilder found = new StringBuilder();
            int count = MiPlayTransport.readDevices(snapshot, controlCenter, (id, name, room) -> found.append(id).append(name).append(room));
            if (count != 2) throw new AssertionError("Wrong device count");
            if (!"aspeaker-aroombspeaker-broom".equals(found.toString())) throw new AssertionError("Invalid device list");
            snapshot.setDataSize(snapshot.dataSize() - 4);
            snapshot.setDataPosition(0);
            if (MiPlayTransport.readDevices(snapshot, controlCenter, (id, name, room) -> {
                throw new AssertionError("Partial snapshot");
            }) != -1) throw new AssertionError("Unexpected format accepted");
        } finally { snapshot.recycle(); }
    }
    public static void run(Context context) throws Exception {
        verifySnapshot(false);
        verifySnapshot(true);
        CountDownLatch callbacks = new CountDownLatch(5), commands = new CountDownLatch(6);
        AtomicReference<String> failure = new AtomicReference<>();
        MiPlayTransport transport = new MiPlayTransport(context, new MiPlayTransport.Listener() {
            @Override public void onReady() { }
            @Override public void onDevice(String id, String name, String room) {
                if (!"fixture".equals(id) || !"音箱 & TV".equals(name) || !"客厅".equals(room)) failure.set("Device parcel misaligned");
                callbacks.countDown();
            }
            @Override public void onLost(String id) { }
            @Override public void onConnection(String id, int state) {
                if (!"fixture".equals(id) || state != 1) failure.set("Connection parcel misaligned");
                callbacks.countDown();
            }
            @Override public void onVolume(String id, double value) {
                if (!("fixture".equals(id) && value == 55.0) && !("other".equals(id) && value == 27.0))
                    failure.set("Volume parcel misaligned");
                callbacks.countDown();
            }
            @Override public void onError(String message) { failure.set(message); }
        });
        try {
            Field callbackField = MiPlayTransport.class.getDeclaredField("callback"); callbackField.setAccessible(true);
            IBinder callback = (IBinder) callbackField.get(transport);
            for (int code : new int[]{3, 21}) callback(callback, code, data -> {
                data.writeInt(1); data.writeString("fixture"); data.writeString("音箱 & TV"); data.writeInt(0);
                data.writeString("first"); data.writeString("second"); data.writeString("third"); data.writeString("客厅");
            });
            callback(callback, 7, data -> { data.writeString("fixture"); data.writeInt(1); });
            callback(callback, 14, data -> {
                HashMap<String, Double> values = new HashMap<>();
                values.put("fixture", 55.0);
                values.put("other", 27.0);
                data.writeMap(values);
            });
            // Optional custom parcelables must be acknowledged without class-loading their contents.
            callback(callback, 10, data -> data.writeString("ignored optional metadata"));
            if (!callbacks.await(3, TimeUnit.SECONDS)) throw new AssertionError("Callbacks did not reach the main thread");
            Field remote = MiPlayTransport.class.getDeclaredField("remote"); remote.setAccessible(true);
            remote.set(transport, new Binder() {
                @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
                    data.enforceInterface(MiPlayTransport.DESCRIPTOR);
                    if (code != 2) { // close() unregisters the fake client
                        int index = 6 - (int) commands.getCount();
                        boolean play = index == 0 || index == 2;
                        int expectedCode = index == 4 ? 18 : index == 5 ? 7 : 17;
                        if (play ? (code != 6 && code != 28) : code != expectedCode) failure.set("Wrong command");
                        String[] expected = index < 2 ? new String[]{"fixture"}
                                : index < 4 ? new String[]{"fixture", "other"} : new String[]{"other"};
                        if (!java.util.Arrays.equals(expected, data.createStringArray())) failure.set("Wrong targets");
                        if (play && data.readString() != null) failure.set("Wrong mirror parameter");
                        if (code == 28 && data.readInt() != 2) failure.set("Wrong audio source");
                        if (code == 17 && data.readInt() != (index == 1 ? 55 : 27)) failure.set("Wrong volume encoding");
                        if (data.dataAvail() != 0) failure.set("Unexpected command trailer");
                        commands.countDown();
                    }
                    reply.writeNoException(); reply.writeInt(0); return true;
                }
            });
            transport.play(new String[]{"fixture"});
            transport.volume(new String[]{"fixture"}, 55);
            transport.play(new String[]{"fixture", "other"});
            transport.volume(new String[]{"fixture", "other"}, 27);
            transport.queryVolume("other");
            transport.stop("other");
            if (!commands.await(3, TimeUnit.SECONDS)) throw new AssertionError("Commands did not reach Binder");
            if (failure.get() != null) throw new AssertionError(failure.get());
        } finally { transport.close(); }
    }
}
