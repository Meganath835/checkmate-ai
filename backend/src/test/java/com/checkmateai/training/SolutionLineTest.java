package com.checkmateai.training;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class SolutionLineTest {

    // Puzzle 7's real data: solution Qg5, stored depth-16 line of 12 half-moves.
    private static final List<String> ENGINE_LINE = List.of(
            "b5g5", "e4e3", "e1e3", "e8c8", "g5g7", "f6d5", "e3f3", "d5f4", "g7c3", "c8b8", "c3f6", "d6c7");

    @Test
    void extendsTheSolutionWithTheEngineContinuation() {
        List<String> line = TrainingService.fullLine(List.of("b5g5"), ENGINE_LINE);
        assertThat(line).hasSize(TrainingService.LINE_PLIES);
        assertThat(line).startsWith("b5g5", "e4e3", "e1e3");
    }

    @Test
    void keepsAMultiMoveSolutionThatMatchesTheLine() {
        List<String> solution = List.of("b5g5", "e4e3", "e1e3");
        assertThat(TrainingService.fullLine(solution, ENGINE_LINE)).startsWith(solution.toArray(String[]::new));
    }

    @Test
    void fallsBackToTheSolutionWhenTheStoredLineDisagrees() {
        assertThat(TrainingService.fullLine(List.of("d2e4"), ENGINE_LINE)).containsExactly("d2e4");
        assertThat(TrainingService.fullLine(List.of("b5g5"), List.of())).containsExactly("b5g5");
    }
}
