package com.pokesim.api;

import com.pokesim.api.dto.ReplayView;
import com.pokesim.service.BattleService;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Replays", description = "Finished battles that one of the players shared")
@RestController
@RequestMapping("/api/v1/replays")
public class ReplayController {
    private final BattleService battles;

    public ReplayController(BattleService battles) { this.battles = battles; }

    @GetMapping("/{battleId}")
    public ReplayView get(@PathVariable UUID battleId) {
        return battles.replay(battleId);
    }
}
