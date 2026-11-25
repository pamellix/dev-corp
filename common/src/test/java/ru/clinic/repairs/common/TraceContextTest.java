package ru.clinic.repairs.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class TraceContextTest {

    @Test
    void parsesVersion00() {
        TraceContext.Parsed parsed = TraceContext.parse(
                "00-39ebaa322f6c700437bd685aff1b83fd-5cdf581dce44d444-01");
        assertNotNull(parsed);
        assertEquals("39ebaa322f6c700437bd685aff1b83fd", parsed.traceId());
        assertEquals("5cdf581dce44d444", parsed.spanId());
    }

    @Test
    void rejectsZeroIdsAndBadShape() {
        assertNull(TraceContext.parse("00-00000000000000000000000000000000-5cdf581dce44d444-01"));
        assertNull(TraceContext.parse("00-39ebaa322f6c700437bd685aff1b83fd-0000000000000000-01"));
        assertNull(TraceContext.parse("01-39ebaa322f6c700437bd685aff1b83fd-5cdf581dce44d444-01"));
        assertNull(TraceContext.parse("nope"));
        assertNull(TraceContext.parse(null));
    }

    @Test
    void newIdsAreNotZero() {
        String trace = TraceContext.newTraceId();
        String span = TraceContext.newSpanId();
        assertNotNull(TraceContext.parse(TraceContext.format(trace, span)));
    }
}
