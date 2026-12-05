package app.tela.core.adb;

import dadb.AdbConnection;
import dadb.AdbKeyPair;
import dadb.AdbStream;
import dadb.Dadb;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.net.Socket;

/** Bridge to dadb's binary-safe connection API with a bounded handshake and idle video reads. */
public final class AdbSocketClient {
    private AdbSocketClient() { }

    public static Dadb connect(String host, int port, AdbKeyPair keys) throws Exception {
        return connect(host, port, keys, 15000);
    }

    public static Dadb connect(String host, int port, AdbKeyPair keys, int handshakeTimeoutMs) throws Exception {
        if (handshakeTimeoutMs <= 0) throw new IllegalArgumentException("A bounded handshake timeout is required");
        Socket socket = new Socket();
        socket.setSoTimeout(handshakeTimeoutMs);
        socket.setKeepAlive(true);
        try {
            socket.connect(new InetSocketAddress(host, port), 5000);
            AdbConnection connection = AdbConnection.Companion.connect(socket, keys, 10000L);
            Dadb client = (Dadb) Proxy.newProxyInstance(Dadb.class.getClassLoader(), new Class<?>[]{Dadb.class}, (proxy, method, arguments) -> {
                switch (method.getName()) {
                    case "open": return connection.open((String) arguments[0]);
                    case "supportsFeature": return connection.supportsFeature((String) arguments[0]);
                    case "close":
                        socket.close();
                        connection.close();
                        return null;
                    case "toString": return "BoundAdbSocket";
                    case "hashCode": return System.identityHashCode(proxy);
                    case "equals": return proxy == arguments[0];
                    default:
                        Class<?>[] types = method.getParameterTypes();
                        Class<?>[] bridgeTypes = new Class<?>[types.length + 1];
                        bridgeTypes[0] = Dadb.class;
                        System.arraycopy(types, 0, bridgeTypes, 1, types.length);
                        Object[] bridgeArguments = new Object[types.length + 1];
                        bridgeArguments[0] = proxy;
                        if (arguments != null) System.arraycopy(arguments, 0, bridgeArguments, 1, arguments.length);
                        try {
                            return Dadb.DefaultImpls.class.getMethod(method.getName(), bridgeTypes).invoke(null, bridgeArguments);
                        } catch (InvocationTargetException error) {
                            throw error.getCause();
                        }
                }
            });
            return new ClientWithTimeout(client, socket).proxy();
        } catch (Throwable failure) {
            socket.close();
            throw failure;
        }
    }

    private static final class ClientWithTimeout {
        final Dadb delegate;
        final Socket socket;
        ClientWithTimeout(Dadb delegate, Socket socket) { this.delegate = delegate; this.socket = socket; }
        Dadb proxy() {
            return (Dadb) Proxy.newProxyInstance(Dadb.class.getClassLoader(), new Class<?>[]{Dadb.class, IdleReadable.class}, (proxy, method, arguments) -> {
                if (method.getName().equals("allowIdleReads")) { socket.setSoTimeout(0); return null; }
                if (method.getName().equals("setReadTimeout")) { socket.setSoTimeout((Integer) arguments[0]); return null; }
                try { return method.invoke(delegate, arguments); }
                catch (InvocationTargetException error) { throw error.getCause(); }
            });
        }
    }

    public interface IdleReadable {
        void allowIdleReads() throws Exception;
        void setReadTimeout(int timeoutMs) throws Exception;
    }
    public static void setReadTimeout(Dadb connection, int timeoutMs) throws Exception {
        if (timeoutMs <= 0) throw new IllegalArgumentException("Read timeout must be positive");
        ((IdleReadable) connection).setReadTimeout(timeoutMs);
    }
    public static void allowIdleReads(Dadb connection) throws Exception {
        ((IdleReadable) connection).allowIdleReads();
    }
}
