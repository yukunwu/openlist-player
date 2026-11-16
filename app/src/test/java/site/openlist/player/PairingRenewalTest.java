package site.openlist.player;

import org.junit.Test;
import static org.junit.Assert.*;

public class PairingRenewalTest {
    @Test public void renewsAutomaticallyAtMostThreeTimesUntilReset() {
        PairingRenewal renewal = new PairingRenewal();
        assertTrue(renewal.renew()); assertTrue(renewal.renew()); assertTrue(renewal.renew());
        assertFalse(renewal.renew()); assertFalse(renewal.renew());
        renewal.reset();
        assertTrue(renewal.renew());
    }
}
