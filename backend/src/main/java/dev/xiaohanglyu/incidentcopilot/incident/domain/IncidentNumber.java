package dev.xiaohanglyu.incidentcopilot.incident.domain;

import java.util.UUID;

/**
 * The number people quote for an incident: {@code INC-XXXX-XXXX-XXXX}, the lowest 60 bits
 * of its UUID in Crockford Base32. The database keeps it unique; a separate database may
 * produce the same number.
 */
public final class IncidentNumber {

    private static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    private static final int SYMBOLS = 12;
    private static final int BITS_PER_SYMBOL = 5;
    private static final long LOWEST_60_BITS = (1L << 60) - 1;

    private IncidentNumber() {
    }

    public static String of(UUID id) {
        long bits = id.getLeastSignificantBits() & LOWEST_60_BITS;

        char[] symbols = new char[SYMBOLS];
        for (int index = SYMBOLS - 1; index >= 0; index--) {
            symbols[index] = ALPHABET.charAt((int) (bits & 0x1F));
            bits >>>= BITS_PER_SYMBOL;
        }

        String encoded = new String(symbols);
        return "INC-" + encoded.substring(0, 4) + "-" + encoded.substring(4, 8) + "-" + encoded.substring(8);
    }
}
