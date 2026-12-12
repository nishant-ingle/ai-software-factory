package dev.softwarefactory.runs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class TemporalCapacityTest {
    @Test
    void workerUsesTwoActivitySlotsByDefaultAndSupportsOverrides() {
        assertEquals(2, TemporalConfiguration.generationWorkerOptions(2).getMaxConcurrentActivityExecutionSize());
        assertEquals(4, TemporalConfiguration.generationWorkerOptions(4).getMaxConcurrentActivityExecutionSize());
        assertThrows(IllegalArgumentException.class, () -> TemporalConfiguration.generationWorkerOptions(0));
    }
}
