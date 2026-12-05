import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;

public final class TelaKeyHelper {
    public static void main(String[] arguments) throws Exception {
        Looper.prepareMainLooper();
        Class<?> managerClass;
        try { managerClass = Class.forName("android.hardware.input.InputManagerGlobal"); }
        catch (ClassNotFoundException unavailable) { managerClass = Class.forName("android.hardware.input.InputManager"); }
        Object manager = managerClass.getDeclaredMethod("getInstance").invoke(null);
        Method inject = managerClass.getMethod("injectInputEvent", InputEvent.class, int.class);
        System.out.println("TELA_KEYS_READY 1");
        System.out.flush();
        BufferedReader input = new BufferedReader(new InputStreamReader(System.in, "UTF-8"));
        String command;
        while ((command = input.readLine()) != null) {
            if (command.equals("ping")) {
                System.out.println("PONG");
            } else if (command.matches("key [0-9]{1,3}")) {
                int code = Integer.parseInt(command.substring(4));
                if (!allowed(code)) {
                    System.out.println("ERROR unsupported key");
                } else {
                    long time = SystemClock.uptimeMillis();
                    KeyEvent down = new KeyEvent(time, time, KeyEvent.ACTION_DOWN, code, 0, 0,
                            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD);
                    KeyEvent up = KeyEvent.changeAction(down, KeyEvent.ACTION_UP);
                    boolean acceptedDown = (Boolean) inject.invoke(manager, down, 0);
                    boolean acceptedUp = (Boolean) inject.invoke(manager, up, 0);
                    System.out.println(acceptedDown && acceptedUp ? "OK" : "ERROR injection rejected");
                }
            } else {
                System.out.println("ERROR unsupported request");
            }
            System.out.flush();
        }
        System.exit(0);
    }

    private static boolean allowed(int code) {
        switch (code) {
            case 3: case 4: case 19: case 20: case 21: case 22: case 23:
            case 24: case 25: case 26: case 82: case 85: case 87: case 88:
            case 164: case 223: case 224: return true;
            default: return false;
        }
    }
}
