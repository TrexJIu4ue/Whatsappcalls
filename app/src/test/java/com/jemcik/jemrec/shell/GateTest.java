package com.jemcik.jemrec.shell;

import org.junit.Test;
import static org.junit.Assert.*;
import java.nio.*;

public class GateTest {
    @Test public void confirmationWithoutAnActiveCallIsRejected() {
        ConsentGate g = new ConsentGate();
        assertFalse(g.confirmConsent(0));
        assertFalse(g.confirmConsent(41));
    }
    @Test public void refusalIsFinal() {
        ConsentGate g = new ConsentGate(); g.detect(21);
        assertTrue(g.finish(21));
        assertFalse(g.confirmConsent(21));
        assertFalse(g.finish(21));
    }
    @Test public void endingWithoutAnAnswerInvalidatesTheCall() {
        ConsentGate g = new ConsentGate(); g.detect(21); g.end();
        assertFalse(g.confirmConsent(21));
    }
    @Test public void staleActionsCannotStartNextCall() {
        ConsentGate g = new ConsentGate(); g.detect(9); g.end(); g.detect(11);
        assertFalse(g.confirmConsent(9)); assertFalse(g.finish(9));
        assertTrue(g.confirmConsent(11));
    }
    @Test public void explicitAnswerPermitsOneStart() {
        ConsentGate g = new ConsentGate(); g.detect(11);
        assertTrue(g.confirmConsent(11));
        assertFalse(g.confirmConsent(11)); assertTrue(g.finish(11)); assertFalse(g.confirmConsent(11));
        g.end(); assertFalse(g.confirmConsent(11));
    }
    @Test public void restartedBridgeForgetsGrant() {
        ConsentGate first = new ConsentGate(); first.detect(3); assertTrue(first.confirmConsent(3));
        ConsentGate next = new ConsentGate(); assertFalse(next.confirmConsent(3)); assertEquals(0, next.id());
    }
    @Test public void stereoKeepsNearAndFarSeparate() {
        ByteBuffer pcm = ByteBuffer.allocate(8);
        Stereo.write(new short[]{100, -200}, new short[]{40, 60, -160, -80}, 2, pcm);
        pcm.flip(); assertEquals(100,pcm.getShort()); assertEquals(50,pcm.getShort());
        assertEquals(-200,pcm.getShort()); assertEquals(-120,pcm.getShort());
    }
}
