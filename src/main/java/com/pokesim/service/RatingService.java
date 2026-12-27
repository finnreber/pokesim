package com.pokesim.service;

import com.pokesim.api.dto.PageResponse;
import com.pokesim.api.dto.PlayerRating;
import com.pokesim.api.error.NotFoundException;
import com.pokesim.persistence.UserEntity;
import com.pokesim.persistence.UserRepository;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Elo ratings: beating a stronger player is worth more, and what one player gains the other loses. */
@Service
public class RatingService {
    private static final int K = 32;   // the most one battle can move a rating

    private final UserRepository users;

    public RatingService(UserRepository users) { this.users = users; }

    /**
     * Rates a finished battle and returns player 1's change. Call it in the transaction that finishes the battle, so that a
     * retried or rejected save rates nothing, and before that transaction loads or writes anything about the two users:
     * the ratings must be read after the lock is held, or two battles ending together would both start from the old rating.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int settle(UUID player1Id, UUID player2Id, UUID winnerId) {
        List<UserEntity> locked = users.lockForRating(List.of(player1Id, player2Id));
        UserEntity p1 = locked.stream().filter(u -> u.getId().equals(player1Id)).findFirst().orElseThrow();
        UserEntity p2 = locked.stream().filter(u -> u.getId().equals(player2Id)).findFirst().orElseThrow();
        double score = winnerId == null ? 0.5 : winnerId.equals(player1Id) ? 1 : 0;
        int change = change(p1.getRating(), p2.getRating(), score);
        p1.addResult(change, score);
        p2.addResult(-change, 1 - score);
        return change;
    }

    /** {@code score} is 1 for a win, 0.5 for a draw and 0 for a loss. */
    static int change(int own, int opponent, double score) {
        double expected = 1 / (1 + Math.pow(10, (opponent - own) / 400.0));
        return (int) Math.round(K * (score - expected));
    }

    @Transactional(readOnly = true)
    public PageResponse<PlayerRating> leaderboard(int page, int size) {
        Page<UserEntity> rated = users.findRated(PageRequest.of(page, size));
        Map<Integer, Long> ranks = new HashMap<>();   // by rating: equal ratings share a rank, which may start on an earlier page
        long position = rated.getPageable().getOffset();
        for (UserEntity u : rated) {
            position++;
            if (!ranks.containsKey(u.getRating())) ranks.put(u.getRating(), ranks.isEmpty() ? rank(u.getRating()) : Long.valueOf(position));
        }
        return PageResponse.of(rated.map(u -> view(u, ranks.get(u.getRating()))));
    }

    @Transactional(readOnly = true)
    public PlayerRating player(String username) {
        UserEntity u = users.findByUsername(username.toLowerCase(Locale.ROOT))
                .orElseThrow(() -> new NotFoundException("No player called " + username));
        boolean played = u.getWins() + u.getLosses() + u.getDraws() > 0;
        return view(u, played ? rank(u.getRating()) : null);
    }

    private Long rank(int rating) {
        return 1 + users.countRatedAbove(rating);
    }

    private static PlayerRating view(UserEntity u, Long rank) {
        return new PlayerRating(rank, u.getUsername(), u.getRating(), u.getWins(), u.getLosses(), u.getDraws());
    }
}
