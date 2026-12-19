package rikka.shizuku;

import androidx.annotation.NonNull;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

class ShizukuServiceConnections {

    private static final Map<String, ShizukuServiceConnection> CACHE = new HashMap<>();

    @NonNull
    static ShizukuServiceConnection get(Shizuku.UserServiceArgs args) {
        String key = args.tag != null ? args.tag : args.componentName.getClassName();

        synchronized (CACHE) {
            ShizukuServiceConnection connection = CACHE.get(key);
            if (connection == null) {
                connection = new ShizukuServiceConnection(args);
                CACHE.put(key, connection);
            }
            return connection;
        }
    }

    static void remove(ShizukuServiceConnection connection) {
        synchronized (CACHE) {
            Iterator<Map.Entry<String, ShizukuServiceConnection>> iterator =
                    CACHE.entrySet().iterator();
            while (iterator.hasNext()) {
                if (iterator.next().getValue() == connection) {
                    iterator.remove();
                }
            }
        }
    }
}
