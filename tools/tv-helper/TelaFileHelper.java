import android.system.Os;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public final class TelaFileHelper {
    private static final String SHARED = "/" + "sdcard";
    private static List<File> roots() throws Exception {
        List<File> result = new ArrayList<>();
        File shared = new File(SHARED).getCanonicalFile();
        if (shared.isDirectory() && shared.canRead()) result.add(shared);
        File[] volumes = new File("/storage").listFiles();
        if (volumes != null) for (File volume : volumes) {
            if (volume.getName().matches("[A-Fa-f0-9]{4}-[A-Fa-f0-9]{4}") && !Files.isSymbolicLink(volume.toPath())) {
                File canonical = volume.getCanonicalFile();
                if (canonical.isDirectory() && canonical.canRead()) result.add(canonical);
            }
        }
        return result;
    }
    private static void clean(String value) {
        if (value.isEmpty() || value.length() > 4096) throw new IllegalArgumentException("Invalid path length");
        for (int index = 0; index < value.length(); index++) if (Character.isISOControl(value.charAt(index))) throw new IllegalArgumentException("Control character rejected");
        for (String component : value.split("/", -1)) if (component.equals("..") || component.equals(".")) throw new IllegalArgumentException("Path traversal rejected");
    }
    private static File safe(String path) throws Exception {
        clean(path);
        if (!(path.equals(SHARED) || path.startsWith(SHARED + "/") || path.equals("/storage/emulated/0") || path.startsWith("/storage/emulated/0/") || path.matches("/storage/[A-Fa-f0-9]{4}-[A-Fa-f0-9]{4}(/.*)?"))) throw new SecurityException("Only shared storage and accessible USB volumes are allowed");
        File canonical = new File(path).getCanonicalFile();
        boolean allowed = false;
        for (File root : roots()) {
            if (canonical.equals(root) || canonical.getPath().startsWith(root.getPath() + "/")) {
                String relative = canonical.getPath().substring(root.getPath().length());
                if (relative.equals("/Android/data") || relative.startsWith("/Android/data/") || relative.equals("/Android/obb") || relative.startsWith("/Android/obb/")) throw new SecurityException("App-private external storage is not exposed");
                allowed = true;
            }
        }
        if (!allowed) throw new SecurityException("Path escapes allowed storage");
        File current = canonical;
        while (current != null) {
            if (Files.isSymbolicLink(current.toPath())) throw new SecurityException("Symbolic links are not supported");
            current = current.getParentFile();
        }
        File parent = new File(path);
        while (parent != null && !parent.getPath().equals(SHARED) && !parent.getPath().equals("/storage/emulated/0")) {
            if (Files.isSymbolicLink(parent.toPath())) throw new SecurityException("Symbolic links are not supported");
            parent = parent.getParentFile();
        }
        return canonical;
    }
    private static void mutable(File path) throws Exception {
        for (File root : roots()) if (root.equals(path)) throw new SecurityException("Storage roots cannot be modified");
    }
    private static JSONObject info(File file) throws Exception {
        JSONObject item = new JSONObject();
        item.put("name", file.getName()); item.put("path", file.getPath());
        item.put("directory", file.isDirectory()); item.put("size", file.isFile() ? file.length() : 0);
        item.put("modified", file.lastModified()); item.put("readable", file.canRead()); item.put("writable", file.canWrite());
        return item;
    }
    public static void main(String[] args) {
        JSONObject response = new JSONObject();
        try {
            if (args.length < 1) throw new IllegalArgumentException("Operation required");
            String operation = args[0]; JSONObject data = new JSONObject();
            if (operation.equals("roots") && args.length == 1) {
                JSONArray values = new JSONArray(); for (File root : roots()) values.put(info(root)); data.put("roots", values);
            } else if (operation.equals("list") && args.length == 2) {
                File directory = safe(args[1]);
                if (!directory.isDirectory() || !directory.canRead()) throw new SecurityException("Directory unavailable or not readable");
                File[] children = directory.listFiles();
                if (children == null) throw new SecurityException("Directory could not be read");
                if (children.length > 3000) throw new IllegalStateException("Directory exceeds 3000 entries; choose a smaller folder");
                Arrays.sort(children, Comparator.comparing(File::isFile).thenComparing(File::getName, String.CASE_INSENSITIVE_ORDER));
                JSONArray entries = new JSONArray();
                for (File child : children) {
                    if (Files.isSymbolicLink(child.toPath()) || child.getName().startsWith(".tela-upload-")) continue;
                    try { entries.put(info(safe(child.getPath()))); } catch (IllegalArgumentException | SecurityException ignored) { }
                }
                data.put("path", directory.getPath()); data.put("entries", entries); data.put("writable", directory.canWrite());
            } else if (operation.equals("stat") && args.length == 2) {
                File file = safe(args[1]); if (!file.exists()) throw new IllegalArgumentException("File no longer exists"); data = info(file);
            } else if (operation.equals("stage") && args.length == 2) {
                File directory = safe(args[1]);
                if (!directory.isDirectory() || !directory.canWrite()) throw new SecurityException("Destination is not writable");
                File temp = safe(new File(directory, ".tela-upload-" + UUID.randomUUID() + ".part").getPath());
                if (!temp.createNewFile()) throw new IllegalStateException("Could not reserve temporary file"); data.put("path", temp.getPath());
            } else if (operation.equals("promote") && args.length == 5) {
                File staged = safe(args[1]); File destination = safe(args[2]); mutable(destination);
                if (!staged.getName().matches("\\.tela-upload-[a-f0-9-]{36}\\.part") || !staged.getParentFile().equals(destination.getParentFile())) throw new SecurityException("Invalid staged upload");
                long expected = Long.parseLong(args[4]);
                if (!staged.isFile() || expected < 0 || staged.length() != expected) throw new IllegalStateException("Upload size mismatch");
                if (destination.isDirectory()) throw new IllegalArgumentException("Cannot replace a directory");
                if (args[3].equals("replace")) Os.rename(staged.getPath(), destination.getPath());
                else if (args[3].equals("new")) {
                    if (destination.exists()) throw new IllegalStateException("Destination already exists");
                    Files.move(staged.toPath(), destination.toPath());
                } else throw new IllegalArgumentException("Unknown conflict policy"); data = info(destination);
            } else if (operation.equals("mkdir") && args.length == 2) {
                File directory = safe(args[1]); mutable(directory);
                if (!directory.mkdir()) throw new IllegalStateException("Cannot create folder; it may already exist"); data = info(directory);
            } else if (operation.equals("rename") && args.length == 3) {
                File source = safe(args[1]); File target = safe(args[2]); mutable(source); mutable(target);
                if (!source.getParentFile().equals(target.getParentFile())) throw new SecurityException("Rename must stay in the same folder");
                if (!source.exists() || target.exists()) throw new IllegalStateException("Source missing or destination exists");
                if (source.isDirectory()) throw new IllegalArgumentException("Only file renaming is supported");
                Files.move(source.toPath(), target.toPath()); data = info(target);
            } else if (operation.equals("remove") && args.length == 2) {
                File file = safe(args[1]); mutable(file);
                if (file.isDirectory()) {
                    String[] contents = file.list();
                    if (contents == null || contents.length != 0) throw new SecurityException("Only empty directories may be deleted");
                }
                if (!file.delete()) throw new IllegalStateException("File could not be deleted");
            } else throw new IllegalArgumentException("Unsupported file operation");
            response.put("ok", true); response.put("data", data);
        } catch (Throwable failure) {
            try { response.put("ok", false); response.put("error", failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage()); }
            catch (Exception ignored) { }
        }
        System.out.println(response.toString()); System.out.flush(); System.exit(0);
    }
}
