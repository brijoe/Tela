import android.content.ClipData;
import android.content.ClipDescription;
import android.os.IBinder;
import android.os.Looper;
import android.os.PersistableBundle;
import android.os.Process;
import android.os.SystemClock;
import android.system.Os;
import android.util.Base64;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** One explicit clipboard-write/paste request. Never reads or subscribes to the clipboard. */
public final class TelaTextHelper {
    private static final int MAX_UTF8_BYTES = 4096;
    private static final int MAX_TEXT_CHARS = 1024;
    private static final int MAX_LINE_BYTES = 6 + ((MAX_UTF8_BYTES + 2) / 3) * 4;
    private static final String PACKAGE = "com.android.shell";
    private static final int PASTE = 279;
    private static final int WAIT_FOR_RESULT = 1;

    private static final class Failure extends Exception {
        final String reason;
        final boolean changed;
        Failure(String reason, boolean changed) {
            this.reason = reason;
            this.changed = changed;
        }
    }

    private static final class WritePermission {
        final Object service;
        final Method check;
        final int operation;
        final int allowed;
        WritePermission(Object service, Method check, int operation, int allowed) {
            this.service = service;
            this.check = check;
            this.operation = operation;
            this.allowed = allowed;
        }
    }

    private static final class Access {
        final Object clipboard;
        final Method setter;
        final Method currentUser;
        final int user;
        final Object input;
        final Method inject;
        final WritePermission permission;

        Access(Object clipboard, Method setter, Method currentUser, int user, Object input, Method inject, WritePermission permission) {
            this.clipboard = clipboard;
            this.setter = setter;
            this.currentUser = currentUser;
            this.user = user;
            this.input = input;
            this.inject = inject;
            this.permission = permission;
        }
    }

    public static void main(String[] args) {
        boolean pasteStarted = false;
        try {
            if (Os.getuid() == 0) {
                Os.setgid(2000);
                Os.setuid(2000);
            }
            if (Process.myUid() != 2000) throw new Failure("UNSUPPORTED_IDENTITY", false);
            Looper.prepareMainLooper();
            Access access = prepare();
            reply("TELA_TEXT_READY 1");
            String value = decode(readRequest(System.in));
            pasteStarted = true;
            paste(access, value);
            reply("PASTE_REQUESTED");
        } catch (Failure error) {
            reply("ERROR " + error.reason + " " + (error.changed ? "1" : "0"));
        } catch (Throwable error) {
            // Do not print throwable messages: platform errors may contain submitted text.
            reply("ERROR INTERNAL_ERROR " + (pasteStarted ? "1" : "0"));
        }
        System.exit(0);
    }

    private static Access prepare() throws Failure {
        Object clipboard;
        Class<?> clipboardType;
        try {
            Method getService = Class.forName("android.os.ServiceManager").getDeclaredMethod("getService", String.class);
            IBinder binder = (IBinder) getService.invoke(null, "clipboard");
            if (binder == null) throw new Failure("CLIPBOARD_UNAVAILABLE", false);
            clipboardType = Class.forName("android.content.IClipboard");
            clipboard = Class.forName("android.content.IClipboard$Stub")
                    .getMethod("asInterface", IBinder.class).invoke(null, binder);
            if (clipboard == null) throw new Failure("CLIPBOARD_UNAVAILABLE", false);
        } catch (Failure error) { throw error; }
        catch (Throwable error) { throw new Failure("CLIPBOARD_UNAVAILABLE", false); }

        Method setter = findSetter(clipboardType);
        if (setter == null) throw new Failure("CLIPBOARD_API_UNAVAILABLE", false);
        Method currentUser;
        int user;
        try {
            currentUser = Class.forName("android.app.ActivityManager").getDeclaredMethod("getCurrentUser");
            user = (Integer) currentUser.invoke(null);
            if (user < 0) throw new Failure("USER_UNAVAILABLE", false);
        } catch (Failure error) { throw error; }
        catch (Throwable error) { throw new Failure("USER_UNAVAILABLE", false); }
        if (setter.getParameterTypes().length == 2 && user != Process.myUid() / 100000) {
            // Android 9's two-argument setter cannot explicitly target another Android user.
            throw new Failure("UNSUPPORTED_USER", false);
        }

        try {
            Class<?> manager;
            try { manager = Class.forName("android.hardware.input.InputManagerGlobal"); }
            catch (ClassNotFoundException unavailable) { manager = Class.forName("android.hardware.input.InputManager"); }
            Object input = manager.getDeclaredMethod("getInstance").invoke(null);
            Method inject = manager.getMethod("injectInputEvent", InputEvent.class, int.class);
            if (input == null) throw new Failure("INPUT_UNAVAILABLE", false);
            Access access = new Access(clipboard, setter, currentUser, user, input, inject, preparePermission());
            checkWritePermission(access, false);
            return access;
        } catch (Failure error) { throw error; }
        catch (Throwable error) { throw new Failure("INPUT_UNAVAILABLE", false); }
    }

    private static WritePermission preparePermission() throws Failure {
        try {
            Method getService = Class.forName("android.os.ServiceManager").getDeclaredMethod("getService", String.class);
            IBinder binder = (IBinder) getService.invoke(null, "appops");
            if (binder == null) throw new Failure("APP_OPS_UNAVAILABLE", false);
            Class<?> serviceType = Class.forName("com.android.internal.app.IAppOpsService");
            Object service = Class.forName("com.android.internal.app.IAppOpsService$Stub")
                    .getMethod("asInterface", IBinder.class).invoke(null, binder);
            if (service == null) throw new Failure("APP_OPS_UNAVAILABLE", false);
            Method check = serviceType.getMethod("checkOperation", int.class, int.class, String.class);
            Class<?> manager = Class.forName("android.app.AppOpsManager");
            java.lang.reflect.Field operation = manager.getDeclaredField("OP_WRITE_CLIPBOARD");
            operation.setAccessible(true);
            int writeClipboard = operation.getInt(null);
            int allowed = manager.getField("MODE_ALLOWED").getInt(null);
            return new WritePermission(service, check, writeClipboard, allowed);
        } catch (Failure error) { throw error; }
        catch (Throwable error) { throw new Failure("APP_OPS_UNAVAILABLE", false); }
    }

    private static void checkWritePermission(Access access, boolean changed) throws Failure {
        try {
            int mode = (Integer) access.permission.check.invoke(access.permission.service,
                    access.permission.operation, Process.myUid(), PACKAGE);
            if (mode != access.permission.allowed) throw new Failure("WRITE_PERMISSION_DENIED", changed);
        } catch (Failure error) { throw error; }
        catch (Throwable error) { throw new Failure("APP_OPS_UNAVAILABLE", changed); }
    }

    private static Method findSetter(Class<?> type) {
        Class<?>[][] signatures = {
            {ClipData.class, String.class, String.class, int.class, int.class},
            {ClipData.class, String.class, String.class, int.class},
            {ClipData.class, String.class, int.class},
            {ClipData.class, String.class},
        };
        for (Class<?>[] signature : signatures) {
            try { return type.getMethod("setPrimaryClip", signature); }
            catch (NoSuchMethodException unavailable) { /* try the next exact known signature */ }
        }
        return null;
    }

    private static String readRequest(InputStream input) throws Exception {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        while (true) {
            int value = input.read();
            if (value < 0) throw new Failure("BAD_REQUEST", false);
            if (value == '\n') break;
            if (value < 0x20 || value > 0x7e || line.size() >= MAX_LINE_BYTES) {
                throw new Failure("BAD_REQUEST", false);
            }
            line.write(value);
        }
        String request = new String(line.toByteArray(), StandardCharsets.US_ASCII);
        if (!request.startsWith("paste ")) throw new Failure("BAD_REQUEST", false);
        return request.substring(6);
    }

    private static String decode(String encoded) throws Failure {
        if (encoded.isEmpty() || encoded.length() % 4 != 0 || !encoded.matches("[A-Za-z0-9+/]*={0,2}")) {
            throw new Failure("TEXT_INVALID", false);
        }
        byte[] bytes;
        try {
            bytes = Base64.decode(encoded, Base64.NO_WRAP);
            if (bytes.length > MAX_UTF8_BYTES || !Base64.encodeToString(bytes, Base64.NO_WRAP).equals(encoded)) {
                throw new Failure("TEXT_INVALID", false);
            }
        } catch (IllegalArgumentException error) { throw new Failure("TEXT_INVALID", false); }
        String value;
        try {
            value = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException error) { throw new Failure("TEXT_INVALID", false); }
        if (value.isEmpty() || value.length() > MAX_TEXT_CHARS) throw new Failure("TEXT_INVALID", false);
        boolean nonBlank = false;
        for (int offset = 0; offset < value.length();) {
            int point = value.codePointAt(offset);
            if (Character.isISOControl(point) || point == 0x2028 || point == 0x2029
                    || (point >= 0xd800 && point <= 0xdfff)) {
                throw new Failure("TEXT_INVALID", false);
            }
            if (!Character.isWhitespace(point) && !Character.isSpaceChar(point)) nonBlank = true;
            offset += Character.charCount(point);
        }
        if (!nonBlank) throw new Failure("TEXT_INVALID", false);
        return value;
    }

    private static void paste(Access access, String value) throws Failure {
        try {
            if ((Integer) access.currentUser.invoke(null) != access.user) throw new Failure("USER_CHANGED", false);
        } catch (Failure error) { throw error; }
        catch (Throwable error) { throw new Failure("USER_UNAVAILABLE", false); }
        ClipData clip = ClipData.newPlainText(null, value);
        PersistableBundle sensitive = new PersistableBundle();
        sensitive.putBoolean("android.content.extra.IS_SENSITIVE", true);
        ClipDescription description = clip.getDescription();
        description.setExtras(sensitive);
        checkWritePermission(access, false);

        try {
            switch (access.setter.getParameterTypes().length) {
                case 2: access.setter.invoke(access.clipboard, clip, PACKAGE); break;
                case 3: access.setter.invoke(access.clipboard, clip, PACKAGE, access.user); break;
                case 4: access.setter.invoke(access.clipboard, clip, PACKAGE, null, access.user); break;
                case 5: access.setter.invoke(access.clipboard, clip, PACKAGE, null, access.user, 0); break;
                default: throw new Failure("CLIPBOARD_API_UNAVAILABLE", false);
            }
        } catch (Failure error) { throw error; }
        catch (Throwable error) {
            // A Binder failure does not prove the remote side did not change the clipboard.
            throw new Failure("CLIPBOARD_WRITE_FAILED", true);
        }
        checkWritePermission(access, true);
        try {
            if ((Integer) access.currentUser.invoke(null) != access.user) throw new Failure("USER_CHANGED", true);
            long time = SystemClock.uptimeMillis();
            KeyEvent down = new KeyEvent(time, time, KeyEvent.ACTION_DOWN, PASTE, 0, 0,
                    KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD);
            KeyEvent up = KeyEvent.changeAction(down, KeyEvent.ACTION_UP);
            boolean acceptedDown;
            boolean acceptedUp;
            boolean upAttempted = false;
            try {
                acceptedDown = (Boolean) access.inject.invoke(access.input, down, WAIT_FOR_RESULT);
                upAttempted = true;
                acceptedUp = (Boolean) access.inject.invoke(access.input, up, WAIT_FOR_RESULT);
            } finally {
                // A down-call failure may still have reached InputDispatcher; release once.
                if (!upAttempted) {
                    try { access.inject.invoke(access.input, up, WAIT_FOR_RESULT); }
                    catch (Throwable ignored) { /* result remains unconfirmed; never paste again */ }
                }
            }
            if (!acceptedDown || !acceptedUp) throw new Failure("PASTE_UNCONFIRMED", true);
        } catch (Failure error) { throw error; }
        catch (Throwable error) { throw new Failure("PASTE_UNCONFIRMED", true); }
    }

    private static void reply(String message) {
        System.out.println(message);
        System.out.flush();
    }
}
