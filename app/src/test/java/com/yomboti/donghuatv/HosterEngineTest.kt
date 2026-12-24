package com.yomboti.donghuatv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HosterEngineTest {
    @Test
    fun parsesPackedMundoDonghuaIframe() {
        val html = """<script>eval(function(p,a,c,k,e,d){return p;}('<0 1="2">',10,3,'iframe|src|https://voe.sx/e/abc123'.split('|'),0,{}))</script>"""
        val found = HosterEngine.parseMundoDonghua(html, "https://www.mundodonghua.com/ver/test/1")
        assertEquals(1, found.size)
        assertEquals("https://voe.sx/e/abc123", found.single().url)
        assertEquals("VOE", found.single().label)
    }

    @Test
    fun labelsCommonResolverHosts() {
        assertEquals("StreamWish / EmbedWish", HosterEngine.label("https://embedwish.com/e/123"))
        assertEquals("VidHide", HosterEngine.label("https://vidhidepro.com/e/123"))
        assertEquals("OK.ru", HosterEngine.label("https://ok.ru/videoembed/123"))
    }

    @Test
    fun extractsPlainIframeWhenPageHasNoPacker() {
        val html = """<iframe src="https://voe.sx/e/xyz"></iframe>"""
        val found = HosterEngine.parseMundoDonghua(html)
        assertTrue(found.any { it.url == "https://voe.sx/e/xyz" })
    }
}
