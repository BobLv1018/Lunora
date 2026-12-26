package com.lladlam.melox.ui.settings

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class SceneBlurTest {
    @Test fun slidingWindowMatchesNaiveClampForEveryChannelAndNarrowImages() {
        val random = Random(43)
        for (w in listOf(1, 2, 13, 64)) for (h in listOf(1, 7, 29)) {
            val pixels = IntArray(w*h) { random.nextInt() or (255 shl 24) }
            val out = IntArray(pixels.size)
            for (r in listOf(0, 1, 3, 12, 32)) {
                smoothSceneRows(pixels, out, w, h, r)
                for (x in 0 until w) for (y in 0 until h) {
                    assertEquals(255, out[x*h+y] ushr 24)
                    for (bit in listOf(16, 8, 0)) {
                        val sum = (-r..r).sumOf { (pixels[y*w+(x+it).coerceIn(0,w-1)] ushr bit) and 255 }
                        assertEquals((sum+r)/(2*r+1), (out[x*h+y] ushr bit) and 255)
                    }
                }
            }
        }
    }
    @Test fun uniformPictureHasNoDarkBorderAtAnyRadius() {
        val a = IntArray(120*80) { 0xffcedefa.toInt() }
        val b = IntArray(a.size)
        val expected = a.copyOf()
        for (r in 0..32) {
            smoothSceneRows(a,b,120,80,r)
            smoothSceneRows(b,a,80,120,r)
            assertArrayEquals(expected,a)
        }
    }
}
