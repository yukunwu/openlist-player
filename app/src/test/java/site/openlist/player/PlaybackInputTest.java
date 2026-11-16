package site.openlist.player;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackInputTest {
    @Test public void heldSeekAccumulatesWithoutCommittingAndAccelerates() {
        PlaybackInput input = new PlaybackInput();
        assertTrue(input.seek(100000, 900000, 1, 0, 1000, true));
        assertEquals(110000, input.pendingSeek());
        assertFalse(input.seek(100000, 900000, 1, 100, 1100, false));
        assertEquals(110000, input.pendingSeek());
        assertFalse(input.seekIdle(1399)); assertTrue(input.seekIdle(1400));
        assertTrue(input.seek(100000, 900000, 1, 2000, 3000, false));
        assertEquals(140000, input.pendingSeek());
        assertTrue(input.seek(100000, 900000, 1, 5000, 6000, false));
        assertEquals(200000, input.pendingSeek());
        assertFalse(input.seekIdle(6299)); assertTrue(input.seekIdle(6300));
        assertEquals(200000, input.finishSeek());
        assertEquals(-1, input.finishSeek());
    }

    @Test public void seekReversalUsesPendingTargetAndCancellationDropsIt() {
        PlaybackInput input = new PlaybackInput();
        input.seek(5000, 60000, 1, 5000, 1000, true);
        assertEquals(60000, input.pendingSeek());
        input.seek(5000, 60000, -1, 0, 1001, true);
        assertEquals(50000, input.pendingSeek());
        assertTrue(input.seekKey(-1)); assertFalse(input.seekKey(1));
        input.seek(5000, 60000, -1, 5000, 6001, false);
        assertEquals(0, input.pendingSeek());
        input.cancelSeek(); assertEquals(-1, input.finishSeek());
        input.seek(20000, -1, 1, 0, 7000, true);
        assertEquals(30000, input.finishSeek());
    }

    @Test public void backClosesOnlyTopmostLayer() {
        assertEquals(PlaybackInput.Back.CLOSE_MENU, PlaybackInput.back(true, false, true));
        assertEquals(PlaybackInput.Back.HIDE_CONTROLS, PlaybackInput.back(false, false, true));
        assertEquals(PlaybackInput.Back.EXIT, PlaybackInput.back(false, false, false));
    }

    @Test public void lockedBackNeverExitsOrRevealsControls() {
        assertEquals(PlaybackInput.Back.LOCKED, PlaybackInput.back(false, true, false));
        assertEquals(PlaybackInput.Back.LOCKED, PlaybackInput.back(false, true, true));
    }

    @Test public void visibleControllerAloneDoesNotChangeRemoteTransportMode() {
        PlaybackInput input = new PlaybackInput();
        assertFalse(input.navigate(true));
        input.enterControls(); assertTrue(input.navigate(true));
        input.leaveControls(); assertFalse(input.navigate(true));
    }

    @Test public void hiddenControlsCannotTrapRemoteNavigation() {
        PlaybackInput input = new PlaybackInput();
        input.enterControls(); assertFalse(input.navigate(false));
    }
}
