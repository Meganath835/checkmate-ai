package com.checkmateai.engine;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class UciProcessTest {

    @Test
    void parsesScoreDepthMultiPvAndPrincipalVariation() {
        EngineResult.Line l = UciProcess.parseInfo(
                "info depth 18 seldepth 29 multipv 2 score cp -13 nodes 466958 nps 730763 time 639 pv b1c3 g8f6 g1f3");
        assertThat(l).isNotNull();
        assertThat(l.multiPv()).isEqualTo(2);
        assertThat(l.depth()).isEqualTo(18);
        assertThat(l.cp()).isEqualTo(-13);
        assertThat(l.mate()).isNull();
        assertThat(l.pv()).containsExactly("b1c3", "g8f6", "g1f3");
    }

    @Test
    void parsesMateScoresAndIgnoresBoundsAndNonPvLines() {
        assertThat(UciProcess.parseInfo("info depth 5 multipv 1 score mate -3 pv e1e2").mate()).isEqualTo(-3);
        assertThat(UciProcess.parseInfo("info depth 12 score cp 20 lowerbound pv e2e4")).isNull();
        assertThat(UciProcess.parseInfo("info string NNUE evaluation enabled")).isNull();
        assertThat(UciProcess.parseInfo("info depth 0 score mate 0")).isNull();
    }
}
