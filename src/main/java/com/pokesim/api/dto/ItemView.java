package com.pokesim.api.dto;

import com.pokesim.engine.Item;

public record ItemView(Item name, Item.Kind kind, String description) {
    /** Null when nothing is held. */
    public static ItemView of(Item item) { return item == Item.NONE ? null : new ItemView(item, item.kind(), item.description()); }
}
