package com.halo.music.online
import com.halo.music.library.Song
import org.junit.Assert.*
import org.junit.Test
class DiscoveryTest {
    fun song(id: Long,title: String,artist: String="Nova") = Song(id,title,artist,"",0,200000,0,0,0,"")
    @Test fun duplicates() {
        assertEquals(recording("Glow","Nova"),recording("Nova - Glow (Official Audio)", "Nova - Topic"))
        assertNotEquals(recording("Glow","Nova"),recording("Glow (Live)","Nova"))
    }
    @Test fun queue() {
        val seed = song(1,"Glow")
        val picks = station(seed,listOf(seed),listOf(song(2,"Glow"),song(3,"Blue")),listOf(song(4,"Podcast"),song(5,"Red","Vega")),listOf(song(6,"Hit","Random"),song(7,"Star")))
        assertEquals(listOf(3L,5L,7L),picks.map { it.id })
    }
}
