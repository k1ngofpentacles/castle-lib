package dev.movingcastle.castlelib.anim;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * A compiled item test for a binding row (lq-214 P1): one {@link Item}, one item {@code #tag}, "the hand is empty", or a test
 * that never matches (an unknown id). Compiled once at parse; {@link #matches} does no string work and allocates nothing.
 */
public final class ItemMatch {
    /** Matches an empty stack ({@code item: "empty"}, {@code other_hand: "empty"}). */
    public static final ItemMatch EMPTY = new ItemMatch(null, null, true, "empty");
    /** Matches any non-empty stack ({@code "*"}). */
    public static final ItemMatch ANY = new ItemMatch(null, null, false, "*");

    private final Item item;
    private final TagKey<Item> tag;
    private final boolean empty;
    private final String text;

    private ItemMatch(Item item, TagKey<Item> tag, boolean empty, String text) {
        this.item = item;
        this.tag = tag;
        this.empty = empty;
        this.text = text;
    }

    /**
     * Compiles {@code text}: {@code #ns:tag} is an item tag, otherwise an item id. An id no registry entry has gives a test that
     * never matches; the caller is told through {@code unknown} (null = no one to tell). Returns null for text that is not an id.
     */
    public static ItemMatch parse(String text, boolean allowEmpty, java.util.function.Consumer<String> unknown) {
        if (allowEmpty && "empty".equals(text)) return EMPTY;
        if ("*".equals(text)) return ANY;
        boolean isTag = text.startsWith("#");
        ResourceLocation id = ResourceLocation.tryParse(isTag ? text.substring(1) : text);
        if (id == null) return null;
        if (isTag) return new ItemMatch(null, TagKey.create(Registries.ITEM, id), false, text);
        Item it = BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        if (it == null && unknown != null) unknown.accept("item " + text + " is not registered; the row never matches");
        return new ItemMatch(it, null, false, text);
    }

    /** True when the stack passes the test. */
    public boolean matches(ItemStack stack) {
        if (empty) return stack.isEmpty();
        if (item != null) return !stack.isEmpty() && stack.is(item);
        if (tag != null) return !stack.isEmpty() && stack.is(tag);
        return this == ANY && !stack.isEmpty();
    }

    /** True for a test that can never match (an unknown item id). */
    public boolean never() {
        return !empty && item == null && tag == null && this != ANY;
    }

    @Override
    public String toString() {
        return text;
    }
}
