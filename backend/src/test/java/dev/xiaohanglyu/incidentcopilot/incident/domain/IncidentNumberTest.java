package dev.xiaohanglyu.incidentcopilot.incident.domain;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IncidentNumberTest {

    @Test
    void encodesTheLowestSixtyBitsInCrockfordBase32() {
        assertThat(IncidentNumber.of(new UUID(0, 0))).isEqualTo("INC-0000-0000-0000");
        assertThat(IncidentNumber.of(new UUID(0, 1))).isEqualTo("INC-0000-0000-0001");
        assertThat(IncidentNumber.of(new UUID(0, 32))).isEqualTo("INC-0000-0000-0010");
        assertThat(IncidentNumber.of(new UUID(0, (1L << 60) - 1))).isEqualTo("INC-ZZZZ-ZZZZ-ZZZZ");
    }

    @Test
    void usesTheCrockfordAlphabetWithoutILOOrU() {
        // 18, 19, 20, 21, 22, 27 are J, K, M, N, P, V: the letters after the skipped I, L, O, U.
        long bits = 18L << 25 | 19L << 20 | 20L << 15 | 21L << 10 | 22L << 5 | 27L;

        assertThat(IncidentNumber.of(new UUID(0, bits))).isEqualTo("INC-0000-00JK-MNPV");
    }

    @Test
    void ignoresEveryBitAboveTheLowestSixty() {
        UUID uuid = UUID.fromString("0193e4b8-7c2a-7d5e-b3f1-2a4c6e8d0f12");
        UUID sameLowBits = new UUID(42, uuid.getLeastSignificantBits() & ((1L << 60) - 1));

        assertThat(IncidentNumber.of(uuid)).isEqualTo(IncidentNumber.of(sameLowBits));
        assertThat(IncidentNumber.of(uuid)).matches("INC-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}");
    }
}
