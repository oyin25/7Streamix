package org.mayweb.streamix;

/**
 * Process-local authorization for the currently entered protected profile.
 *
 * The backend profile credential is deliberately NOT persisted here. Trusted
 * credentials are encrypted by StreamixProfileCredentialStore and are copied
 * into this process-local holder only after PIN/device authentication succeeds.
 */
public final class StreamixProfileAccess {

    private static int activeProfileId = 0;
    private static String activeProfileToken = "";

    private StreamixProfileAccess() {
    }

    public static synchronized void activate(
            int profileId,
            String profileToken
    ) {
        if (profileId <= 0 || profileToken == null || profileToken.trim().isEmpty()) {
            clear();
            return;
        }

        activeProfileId = profileId;
        activeProfileToken = profileToken.trim();
    }

    public static synchronized String getToken(int profileId) {
        if (profileId <= 0 || profileId != activeProfileId) {
            return "";
        }

        return activeProfileToken != null ? activeProfileToken : "";
    }

    public static synchronized boolean hasActiveToken(int profileId) {
        return profileId > 0
                && profileId == activeProfileId
                && activeProfileToken != null
                && !activeProfileToken.trim().isEmpty();
    }

    public static synchronized int getActiveProfileId() {
        return activeProfileId;
    }

    public static synchronized void clear() {
        activeProfileId = 0;
        activeProfileToken = "";
    }
}
