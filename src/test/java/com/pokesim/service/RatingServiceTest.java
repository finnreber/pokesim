package com.pokesim.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RatingServiceTest {
    @Test @DisplayName("equal players move 16 points, an upset moves more, an expected win less, and an equal draw nothing")
    void eloChange() {
        assertEquals(16, RatingService.change(1000, 1000, 1));
        assertEquals(-16, RatingService.change(1000, 1000, 0));
        assertEquals(0, RatingService.change(1000, 1000, 0.5));
        assertEquals(29, RatingService.change(1000, 1400, 1));
        assertEquals(3, RatingService.change(1400, 1000, 1));
        assertEquals(-13, RatingService.change(1400, 1000, 0.5));
    }
}
