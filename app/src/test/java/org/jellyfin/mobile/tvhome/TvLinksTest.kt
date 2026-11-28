package org.jellyfin.mobile.tvhome

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class TvLinksTest : FunSpec({
    test("a voice request keeps its words, encoded, and what was asked for") {
        TvLinks.voiceLink("Rocío Dúrcal", "vnd.android.cursor.item/artist") shouldBe "search/artist/Roc%C3%ADo%20D%C3%BArcal"
        TvLinks.voiceLink("Viaje Estelar", "vnd.android.cursor.item/album") shouldBe "search/album/Viaje%20Estelar"
        TvLinks.voiceLink("Despegue", "vnd.android.cursor.item/audio") shouldBe "search/song/Despegue"
    }

    test("without a known focus it is any kind; without words, the kind alone") {
        TvLinks.voiceLink("El viaje infinito", null) shouldBe "search/any/El%20viaje%20infinito"
        TvLinks.voiceLink("algo", "vnd.android.cursor.item/*") shouldBe "search/any/algo"
        TvLinks.voiceLink(null, null) shouldBe "search/any/"
        TvLinks.voiceLink("   ", "vnd.android.cursor.item/genre") shouldBe "search/genre/"
    }

    test("characters that could break the link are encoded") {
        TvLinks.voiceLink("AC/DC & más?", null) shouldBe "search/any/AC%2FDC%20%26%20m%C3%A1s%3F"
    }
})
