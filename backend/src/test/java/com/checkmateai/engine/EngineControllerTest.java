package com.checkmateai.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.checkmateai.common.error.ApiException;

class EngineControllerTest {

    // Game-over positions are answered without touching the engine, so no engine is needed here.
    private final EngineController controller = new EngineController(null);

    @Test
    void checkmateIsReportedAsMateZeroForTheWinner() {
        // Fool's mate: White is checkmated, Black has won.
        var e = controller.evaluate(new EngineController.EvaluateRequest(
                "rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3"));
        assertThat(e.mate()).isZero();
        assertThat(e.cp()).isEqualTo(-1);
    }

    @Test
    void stalemateIsLevel() {
        var e = controller.evaluate(new EngineController.EvaluateRequest("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1"));
        assertThat(e.cp()).isZero();
        assertThat(e.mate()).isNull();
    }

    @Test
    void rejectsPositionsStockfishShouldNotSee() {
        assertThatThrownBy(() -> EngineController.legalBoard("")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> EngineController.legalBoard("8/8/8/8/8/8/8/K7 w - - 0 1")).isInstanceOf(ApiException.class);
        // Black to move would mean White's king is in check with White not to move.
        assertThatThrownBy(() -> EngineController.legalBoard("4k3/8/8/8/8/8/4r3/4K3 b - - 0 1")).isInstanceOf(ApiException.class);
        assertThat(EngineController.legalBoard("4k3/8/8/8/8/8/4r3/4K3 w - - 0 1")).isNotNull();
    }
}
