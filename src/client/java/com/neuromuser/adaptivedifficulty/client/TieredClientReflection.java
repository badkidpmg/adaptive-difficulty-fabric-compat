package com.neuromuser.adaptivedifficulty.client;

import com.neuromuser.adaptivedifficulty.event.TieredRarity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Reflection-only access to the TierZ data needed by the reforge odds panel.
 *
 * <p>No TierZ class is referenced in this class's constant pool, so the client
 * entrypoint can stay loaded on a client without TierZ installed. Every method
 * fails soft and returns an empty result when TierZ is absent or its API
 * changes.</p>
 */
public final class TieredClientReflection {

    private static boolean resolved;
    private static boolean unavailable;
    private static Method getAttributeIdMethod;
    private static Method isValidMethod;
    private static Method getWeightMethod;
    private static Method getIdMethod;
    private static Field attributeLoaderField;
    private static Field configField;
    private static Field reforgeModifierField;

    private TieredClientReflection() {
    }

    public static boolean isAvailable() {
        return resolve() && !unavailable;
    }

    /** Current TierZ attribute id, or {@code null} for an unmodified item. */
    public static Identifier getAttributeId(ItemStack stack) {
        if (!isAvailable() || stack == null || stack.isEmpty()) {
            return null;
        }
        try {
            Object id = getAttributeIdMethod.invoke(null, stack);
            return id instanceof Identifier identifier ? identifier : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return null;
        }
    }

    /** Current rarity rank, or -1 when the item has no TierZ attribute. */
    public static int getCurrentRank(ItemStack stack) {
        Identifier id = getAttributeId(stack);
        if (id == null) {
            return -1;
        }

        Object attribute = getAttributes().get(id);
        int weight = attribute == null ? -1 : getWeight(attribute);
        return TieredRarity.rankOf(id, weight);
    }

    public static boolean isUnique(ItemStack stack) {
        return getCurrentRank(stack) >= TieredRarity.UNIQUE.getRank();
    }

    /**
     * Valid attribute pool for an item, including zero-weight attributes so the
     * panel can model TierZ's reforge {@code +1} pass. The list is empty when
     * TierZ is unavailable or the item has no matching attributes.
     */
    public static List<PoolEntry> getAttributePool(Item item) {
        if (!isAvailable() || item == null) {
            return List.of();
        }

        Map<Identifier, ?> attributes = getAttributes();
        if (attributes.isEmpty()) {
            return List.of();
        }

        Identifier itemId = Registries.ITEM.getId(item);
        List<PoolEntry> pool = new ArrayList<>();

        for (Map.Entry<Identifier, ?> entry : attributes.entrySet()) {
            Object attribute = entry.getValue();
            if (attribute == null || !isValid(attribute, itemId)) {
                continue;
            }

            Identifier id = parseId(getId(attribute));
            if (id == null) {
                id = entry.getKey();
            }
            if (id == null) {
                continue;
            }

            pool.add(new PoolEntry(id, getWeight(attribute)));
        }

        return pool;
    }

    /** TierZ's reforge weight multiplier, or the vanilla default of 0.9. */
    public static float getReforgeModifier() {
        if (!isAvailable() || configField == null || reforgeModifierField == null) {
            return 0.9f;
        }
        try {
            Object config = configField.get(null);
            return config == null ? 0.9f : reforgeModifierField.getFloat(config);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return 0.9f;
        }
    }

    private static synchronized boolean resolve() {
        if (resolved) {
            return !unavailable;
        }
        resolved = true;

        try {
            Class<?> modifierUtils = Class.forName("draylar.tiered.api.ModifierUtils");
            getAttributeIdMethod = modifierUtils.getMethod("getAttributeId", ItemStack.class);

            Class<?> potentialAttribute = Class.forName("draylar.tiered.api.PotentialAttribute");
            isValidMethod = potentialAttribute.getMethod("isValid", Identifier.class);
            getWeightMethod = potentialAttribute.getMethod("getWeight");
            getIdMethod = potentialAttribute.getMethod("getID");

            Class<?> tiered = Class.forName("draylar.tiered.Tiered");
            attributeLoaderField = tiered.getField("ATTRIBUTE_DATA_LOADER");
        } catch (ClassNotFoundException | NoSuchMethodException | NoSuchFieldException
                 | LinkageError | RuntimeException exception) {
            unavailable = true;
            return false;
        }

        // Config is optional: a missing or renamed field only means the panel
        // falls back to TierZ's default 0.9 reforge modifier.
        try {
            Class<?> configInit = Class.forName("draylar.tiered.config.ConfigInit");
            configField = configInit.getField("CONFIG");
            reforgeModifierField = configField.getType().getField("reforgeModifier");
        } catch (ClassNotFoundException | NoSuchFieldException | LinkageError
                 | RuntimeException exception) {
            configField = null;
            reforgeModifierField = null;
        }

        return true;
    }

    private static Map<Identifier, ?> getAttributes() {
        if (!isAvailable() || attributeLoaderField == null) {
            return Map.of();
        }

        try {
            Object loader = attributeLoaderField.get(null);
            if (loader == null) {
                return Map.of();
            }

            Method getter = loader.getClass().getMethod("getItemAttributes");
            Object value = getter.invoke(loader);
            if (value instanceof Map<?, ?> map) {
                @SuppressWarnings("unchecked")
                Map<Identifier, ?> typed = (Map<Identifier, ?>) map;
                return typed;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            // Fail soft: the panel simply shows no odds.
        }

        return Map.of();
    }

    private static boolean isValid(Object attribute, Identifier itemId) {
        try {
            return Boolean.TRUE.equals(isValidMethod.invoke(attribute, itemId));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return false;
        }
    }

    private static int getWeight(Object attribute) {
        try {
            Object value = getWeightMethod.invoke(attribute);
            return value instanceof Number number ? number.intValue() : 0;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return 0;
        }
    }

    private static String getId(Object attribute) {
        try {
            Object value = getIdMethod.invoke(attribute);
            return value instanceof String string ? string : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return null;
        }
    }

    private static Identifier parseId(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Identifier.tryParse(value);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    /** One valid TierZ attribute and its base (non-reforge) weight. */
    public record PoolEntry(Identifier id, int weight) {
    }
}
