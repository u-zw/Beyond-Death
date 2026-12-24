package dev.deathcam;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

/** Lets the Second Chance rematch copy be drawn with a real player's skin. (Ghost sharing over a relay was removed: no networking.) */
public final class GhostPeers {
    private static final Map<Object, Object> skinByEntity = new IdentityHashMap<>();
    private static final Map<Object, UUID> realByEntity = new IdentityHashMap<>();

    private GhostPeers() {}

    public static void lendSkin(Object entity, UUID real) { realByEntity.put(entity, real); }
    public static void dropSkin(Object entity) { realByEntity.remove(entity); skinByEntity.remove(entity); }
    public static void lendSkinObject(Object entity, Object skin) { if (skin != null) skinByEntity.put(entity, skin); }
    public static Object skinObject(Object entity) { return skinByEntity.isEmpty() ? null : skinByEntity.get(entity); }

    /** The real player behind a copy (so the skin can be looked up), or null for any other entity. */
    public static UUID realUuid(Object entity) {
        return realByEntity.isEmpty() ? null : realByEntity.get(entity);
    }
}
