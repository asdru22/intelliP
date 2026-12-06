package com.asdrucorp.intellip.update;

import java.time.Instant;

/**
 * What the updater remembers between runs.
 *
 * @param checkOnStartup look for a newer release when the IDE starts
 * @param skipped        the version the user chose to skip (not offered again on startup), or null
 * @param lastCheck      when the last automatic or manual check finished, or null
 */
public record UpdateState(boolean checkOnStartup, String skipped, Instant lastCheck) {

    public static final UpdateState DEFAULT = new UpdateState(true, null, null);

    public UpdateState withCheckOnStartup(boolean checkOnStartup) {
        return new UpdateState(checkOnStartup, skipped, lastCheck);
    }

    public UpdateState withSkipped(String skipped) {
        return new UpdateState(checkOnStartup, skipped, lastCheck);
    }

    public UpdateState withLastCheck(Instant lastCheck) {
        return new UpdateState(checkOnStartup, skipped, lastCheck);
    }
}
