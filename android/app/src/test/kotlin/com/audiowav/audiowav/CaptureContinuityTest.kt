package com.audiowav.audiowav

import org.junit.Assert.*
import org.junit.Test

class CaptureContinuityTest {
    @Test fun startupNeedsConfirmedAudioButLaterPausesDoNotTimeOut() {
        val state = CaptureContinuity(1000)
        assertFalse(state.startupTimedOut(12999))
        assertTrue(state.startupTimedOut(13000))
        state.observe(13001, true)
        assertTrue(state.recent(14000))
        assertFalse(state.recent(15000))
        assertFalse(state.startupTimedOut(100000))
    }
    @Test fun sourceControlThatSilencesCaptureFallsBackAfterVerification() {
        val state = CaptureContinuity(0)
        state.observe(500, true); state.muted(true, 600)
        assertTrue(state.holdForVerification(2200))
        assertFalse(state.controlSilencedInput(2200))
        assertTrue(state.controlSilencedInput(2600))
        state.muted(false, 2600)
        assertFalse(state.controlSilencedInput(10000))
    }
    @Test fun confirmedControlSurvivesOrdinarySongPauseAndCanBeReacquired() {
        val state = CaptureContinuity(0)
        state.observe(500, true); state.muted(true, 600)
        state.observe(900, true)
        assertFalse(state.holdForVerification(1000))
        assertFalse(state.recent(3000))
        assertFalse(state.controlSilencedInput(3000))
        state.muted(false, 3000)
        state.observe(10000, true); state.muted(true, 10000)
        assertTrue(state.holdForVerification(10100))
        state.observe(10300, true)
        assertFalse(state.holdForVerification(11000))
        assertFalse(state.controlSilencedInput(14000))
    }
    @Test fun bufferedAudioImmediatelyAfterMuteDoesNotProveContinuity() {
        val state = CaptureContinuity(0)
        state.observe(100, true); state.muted(true, 200)
        state.observe(250, true)
        assertTrue(state.controlSilencedInput(2500))
    }
}
