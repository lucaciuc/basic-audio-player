package com.ferhatozcelik.jetpackcomposetemplate.repeat

import androidx.media3.common.Player
import com.ferhatozcelik.jetpackcomposetemplate.repeat.RepeatPolicy.Mode
import com.ferhatozcelik.jetpackcomposetemplate.repeat.RepeatPolicy.Move
import org.junit.Assert.assertEquals
import org.junit.Test

class RepeatPolicyTest {

    private val policy = RepeatPolicy()

    @Test
    fun offPlaysThrough() {
        policy.set(Mode.OFF, 5)
        assertEquals(0, policy.count) // A count means nothing without repeating
        assertEquals(Player.REPEAT_MODE_OFF, policy.playerMode())
    }

    @Test
    fun allForever() {
        policy.set(Mode.ALL, 0)
        repeat(10) {
            policy.onMove(Move.WRAP)
            assertEquals(Player.REPEAT_MODE_ALL, policy.playerMode())
        }
    }

    @Test
    fun allThreeTimesStopsRepeatingOnTheLastPass() {
        policy.set(Mode.ALL, 3)
        assertEquals(Player.REPEAT_MODE_ALL, policy.playerMode())
        policy.onMove(Move.NEXT)
        policy.onMove(Move.JUMP) // Skipping around doesn't count as a pass
        assertEquals(1, policy.progress)
        policy.onMove(Move.WRAP)
        assertEquals(2, policy.progress)
        assertEquals(Player.REPEAT_MODE_ALL, policy.playerMode())
        policy.onMove(Move.WRAP)
        assertEquals(3, policy.progress)
        assertEquals(Player.REPEAT_MODE_OFF, policy.playerMode()) // Ends after this pass
    }

    @Test
    fun allWithASingleItemCountsItsRepeats() {
        policy.set(Mode.ALL, 2)
        policy.onMove(Move.SAME_AGAIN)
        assertEquals(Player.REPEAT_MODE_OFF, policy.playerMode())
    }

    @Test
    fun oneTwiceThenMovesOnAndCountsAgainForTheNextSong() {
        policy.set(Mode.ONE, 2)
        assertEquals(Player.REPEAT_MODE_ONE, policy.playerMode())
        policy.onMove(Move.SAME_AGAIN)
        assertEquals(Player.REPEAT_MODE_OFF, policy.playerMode()) // Second play: then on to the next
        policy.onMove(Move.NEXT)
        assertEquals(1, policy.progress)
        assertEquals(Player.REPEAT_MODE_ONE, policy.playerMode())
    }

    @Test
    fun oneForever() {
        policy.set(Mode.ONE, 0)
        repeat(5) { policy.onMove(Move.SAME_AGAIN) }
        assertEquals(Player.REPEAT_MODE_ONE, policy.playerMode())
    }

    @Test
    fun overrideHoldsTheModeAndPausesCounting() {
        policy.set(Mode.ALL, 2)
        policy.override = Player.REPEAT_MODE_ONE
        repeat(5) { policy.onMove(Move.SAME_AGAIN) }
        assertEquals(Player.REPEAT_MODE_ONE, policy.playerMode())
        assertEquals(1, policy.progress)
        policy.override = null
        assertEquals(Player.REPEAT_MODE_ALL, policy.playerMode())
    }

    @Test
    fun restartCountsFromTheStart() {
        policy.set(Mode.ALL, 2)
        policy.onMove(Move.WRAP)
        policy.restart()
        assertEquals(Player.REPEAT_MODE_ALL, policy.playerMode())
    }

    @Test
    fun countIsCapped() {
        policy.set(Mode.ONE, 1000)
        assertEquals(RepeatPolicy.MAX_COUNT, policy.count)
        policy.set(Mode.ONE, 1)
        assertEquals(0, policy.count) // Once is no repeat: forever is the useful reading of the button
    }
}
