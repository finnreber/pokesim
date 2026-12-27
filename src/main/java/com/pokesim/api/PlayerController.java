package com.pokesim.api;

import com.pokesim.api.dto.PageResponse;
import com.pokesim.api.dto.PlayerRating;
import com.pokesim.service.RatingService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Players", description = "Ratings from battles between players; battles against the AI do not count")
@RestController
@RequestMapping("/api/v1")
public class PlayerController {
    private final RatingService ratings;

    public PlayerController(RatingService ratings) { this.ratings = ratings; }

    /** Everyone with at least one rated battle, best first. */
    @GetMapping("/leaderboard")
    public PageResponse<PlayerRating> leaderboard(@RequestParam(defaultValue = "0") @Min(0) int page,
                                                  @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
        return ratings.leaderboard(page, size);
    }

    @SecurityRequirement(name = "bearerAuth")
    @GetMapping("/players/{username}")
    public PlayerRating player(@PathVariable String username) {
        return ratings.player(username);
    }
}
