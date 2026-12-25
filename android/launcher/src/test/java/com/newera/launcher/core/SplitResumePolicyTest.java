package com.newera.launcher.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class SplitResumePolicyTest {
    @Test public void onlyFreshDistinctValidPairsCanResume() {
        long now = 1000000L;
        assertTrue(SplitResumePolicy.eligible(now-300000,now,250,"maps","music"));
        assertTrue(SplitResumePolicy.eligible(now,now,750,"maps","music"));
        assertFalse(SplitResumePolicy.eligible(now-300001,now,500,"maps","music"));
        assertFalse(SplitResumePolicy.eligible(now+1,now,500,"maps","music"));
        assertFalse(SplitResumePolicy.eligible(0,now,500,"maps","music"));
        assertFalse(SplitResumePolicy.eligible(now,now,500,"maps","maps"));
        assertFalse(SplitResumePolicy.eligible(now,now,249,"maps","music"));
        assertFalse(SplitResumePolicy.eligible(now,now,751,"maps","music"));
        assertFalse(SplitResumePolicy.eligible(now,now,500,null,"music"));
    }
}
