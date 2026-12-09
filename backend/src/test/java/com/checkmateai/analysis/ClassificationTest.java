package com.checkmateai.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

class ClassificationTest {

    static final AnalysisProperties PROPS = new AnalysisProperties(16, 10, 22, 5.0, 10.0, 15.0, 20.0);

    @Test
    void winProbabilityIsSymmetricAndBounded() {
        assertThat(WinProbability.fromCp(0)).isCloseTo(50.0, within(0.001));
        assertThat(WinProbability.fromCp(300) + WinProbability.fromCp(-300)).isCloseTo(100.0, within(0.001));
        assertThat(WinProbability.fromCp(100_000)).isLessThanOrEqualTo(100.0);
        assertThat(WinProbability.of(null, 3)).isEqualTo(100.0);
        assertThat(WinProbability.of(null, -2)).isEqualTo(0.0);
        assertThat(WinProbability.of(-10_000, 0)).isCloseTo(0.0, within(0.1));
    }

    @Test
    void classifiesByWinPercentLostUsingDocumentedThresholds() {
        assertThat(Classification.classify(30, true, PROPS)).isEqualTo(Classification.BEST);
        assertThat(Classification.classify(0.3, false, PROPS)).isEqualTo(Classification.BEST);
        assertThat(Classification.classify(4.9, false, PROPS)).isEqualTo(Classification.GOOD);
        assertThat(Classification.classify(5.0, false, PROPS)).isEqualTo(Classification.INACCURACY);
        assertThat(Classification.classify(10.0, false, PROPS)).isEqualTo(Classification.MISTAKE);
        assertThat(Classification.classify(15.0, false, PROPS)).isEqualTo(Classification.BLUNDER);
    }

    @Test
    void accuracyDecreasesWithLossAndIsClamped() {
        assertThat(WinProbability.moveAccuracy(0)).isCloseTo(100.0, within(0.01));
        assertThat(WinProbability.moveAccuracy(10)).isLessThan(WinProbability.moveAccuracy(5));
        assertThat(WinProbability.moveAccuracy(100)).isGreaterThanOrEqualTo(0.0);
    }

    @Test
    void povWinFlipsForBlack() {
        assertThat(GameAnalyzer.povWin(200, null, true) + GameAnalyzer.povWin(200, null, false))
                .isCloseTo(100.0, within(0.001));
    }
}
