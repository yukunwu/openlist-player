package site.openlist.player;

/** Bounds unattended QR renewal; each renewal still uses a fresh, short-lived pairing server. */
final class PairingRenewal {
    static final int AUTOMATIC_LIMIT = 3;
    private int automatic;

    boolean renew() {
        if (automatic >= AUTOMATIC_LIMIT) return false;
        automatic++;
        return true;
    }
    void reset() { automatic = 0; }
}
