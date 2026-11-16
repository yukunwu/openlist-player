package site.openlist.player;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackPolicyTest {
    @Test public void timeLabelsSwitchToHoursAtOneHour() {
        assertEquals("00:00", PlaybackPolicy.time(-1));
        assertEquals("59:59", PlaybackPolicy.time(3599999));
        assertEquals("1:00:00", PlaybackPolicy.time(3600000));
        assertEquals("2:00:00", PlaybackPolicy.time(7200000));
        assertEquals("0:00:11", PlaybackPolicy.time(11000, true));
    }
    @Test public void stepsAccelerateAtHoldThresholds() {
        assertEquals(10000, PlaybackPolicy.seekStep(1999));
        assertEquals(30000, PlaybackPolicy.seekStep(2000));
        assertEquals(30000, PlaybackPolicy.seekStep(4999));
        assertEquals(60000, PlaybackPolicy.seekStep(5000));
    }
    @Test public void vlcBufferEstimateRequiresFullBufferAndClampsAtDuration() {
        assertEquals(10000, PlaybackPolicy.bufferedPosition(10000, 60000, false, 1000));
        assertEquals(11000, PlaybackPolicy.bufferedPosition(10000, 60000, true, 1000));
        assertEquals(60000, PlaybackPolicy.bufferedPosition(59500, 60000, true, 1000));
        assertEquals(11000, PlaybackPolicy.bufferedPosition(10000, 0, true, 1000));
    }
}
