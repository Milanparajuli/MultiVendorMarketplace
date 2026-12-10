package com.multivendor.marketplace.catalog.discovery;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DiversifyTest {

    final UUID phones = UUID.randomUUID();
    final UUID cases = UUID.randomUUID();

    @Test
    void spreadsCategoriesCapsAtFourAndSkipsWhatWasBought() {
        List<Recommendations.Scored> scored = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            scored.add(new Recommendations.Scored(UUID.randomUUID(), phones, 10 - i * 0.1));
        }
        Recommendations.Scored aCase = new Recommendations.Scored(UUID.randomUUID(), cases, 6);
        Recommendations.Scored bought = new Recommendations.Scored(UUID.randomUUID(), cases, 50);
        scored.add(aCase);
        scored.add(bought);

        List<UUID> picked = Recommendations.diversify(scored, Set.of(bought.id()), Set.of(), 10);
        assertThat(picked).doesNotContain(bought.id());
        assertThat(picked).hasSize(5);                       // 4 phones at most, then the case
        assertThat(picked.indexOf(aCase.id())).isLessThan(3); // 6 beats a third phone (9.8 / 2)
    }

    @Test
    void keepsSeedsOnlyWhenThereIsNotEnoughElse() {
        Recommendations.Scored seed = new Recommendations.Scored(UUID.randomUUID(), phones, 9);
        Recommendations.Scored other = new Recommendations.Scored(UUID.randomUUID(), cases, 1);
        assertThat(Recommendations.diversify(List.of(seed, other), Set.of(), Set.of(seed.id()), 2)).containsExactly(seed.id(), other.id());
        assertThat(Recommendations.diversify(List.of(seed, other), Set.of(), Set.of(seed.id()), 1)).containsExactly(other.id());
    }
}
