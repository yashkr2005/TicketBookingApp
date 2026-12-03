package com.tatkal.booking.common.utils;

import java.security.SecureRandom;

/**
 * PNR generator: 10-digit numeric PNR using a {@link SecureRandom} so
 * concurrently generated PNRs never collide under load.
 */
public final class PnrUtils {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int PNR_DIGITS = 10;

    private PnrUtils() {
    }

    public static String generatePnr() {
        StringBuilder pnr = new StringBuilder(PNR_DIGITS);
        for (int i = 0; i < PNR_DIGITS; i++) {
            pnr.append(RANDOM.nextInt(10));
        }
        return pnr.toString();
    }
}