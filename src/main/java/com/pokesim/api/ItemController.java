package com.pokesim.api;

import com.pokesim.api.dto.ItemView;
import com.pokesim.engine.Item;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Items", description = "Everything a Pokemon can hold")
@RestController
@RequestMapping("/api/v1/items")
public class ItemController {
    private static final List<ItemView> ALL = Arrays.stream(Item.values()).map(ItemView::of).filter(Objects::nonNull).toList();

    @GetMapping
    public List<ItemView> list() { return ALL; }
}
