package com.example.domain

import com.example.data.model.AspectPreset
import com.example.data.model.FilterPreset
import com.example.data.model.TemplatePreset
import com.example.data.model.TransitionKind

object TemplateCatalog {
    val categories = listOf("Semua", "Reels", "Vlog", "Produk", "Kenangan")

    val templates = listOf(
        TemplatePreset(
            id = "reels-cepat",
            name = "Reels Ritme Cepat",
            category = "Reels",
            description = "Potongan 2,5 detik dengan transisi kilat & warna tajam",
            aspect = AspectPreset.RATIO_9_16,
            filter = FilterPreset.VIVID,
            transition = TransitionKind.FLASH,
            clipDurationUs = 2_500_000L,
            titleOverlay = "HIGHLIGHT HARI INI",
        ),
        TemplatePreset(
            id = "vlog-sinematik",
            name = "Vlog Sinematik",
            category = "Vlog",
            description = "Rasio lebar 16:9 dengan kontras film & transisi larut",
            aspect = AspectPreset.RATIO_16_9,
            filter = FilterPreset.CINEMATIC,
            transition = TransitionKind.DISSOLVE,
            clipDurationUs = 4_000_000L,
            titleOverlay = "CATATAN PERJALANAN",
        ),
        TemplatePreset(
            id = "produk-estetik",
            name = "Showcase Produk",
            category = "Produk",
            description = "Vertikal 4:5 bernuansa hangat untuk katalog toko",
            aspect = AspectPreset.RATIO_4_5,
            filter = FilterPreset.WARM,
            transition = TransitionKind.SLIDE_LEFT,
            clipDurationUs = 3_000_000L,
            titleOverlay = "KOLEKSI TERBARU",
        ),
        TemplatePreset(
            id = "cerita-mono",
            name = "Cerita Monokrom",
            category = "Kenangan",
            description = "Hitam putih kontras tinggi dengan pudar halus",
            aspect = AspectPreset.RATIO_1_1,
            filter = FilterPreset.BW,
            transition = TransitionKind.FADE,
            clipDurationUs = 3_500_000L,
            titleOverlay = "MOMEN ABADI",
        ),
        TemplatePreset(
            id = "retro-santai",
            name = "Retro Akhir Pekan",
            category = "Vlog",
            description = "Tone nostalgia lembut dengan zoom masuk halus",
            aspect = AspectPreset.RATIO_9_16,
            filter = FilterPreset.RETRO,
            transition = TransitionKind.ZOOM_IN,
            clipDurationUs = 3_200_000L,
            titleOverlay = "AKHIR PEKAN",
        ),
        TemplatePreset(
            id = "shorts-caption",
            name = "Shorts Viral 9:16",
            category = "Reels",
            description = "Format vertikal cepat siap auto-caption & transkrip",
            aspect = AspectPreset.RATIO_9_16,
            filter = FilterPreset.GOLDEN,
            transition = TransitionKind.ZOOM_IN,
            clipDurationUs = 2_800_000L,
            titleOverlay = "POIN PENTING",
        ),
        TemplatePreset(
            id = "podcast-studio",
            name = "Podcast Studio",
            category = "Vlog",
            description = "Tampilan 16:9 jernih cocok untuk isolasi vokal & potong jeda",
            aspect = AspectPreset.RATIO_16_9,
            filter = FilterPreset.TEAL_AMBER,
            transition = TransitionKind.DISSOLVE,
            clipDurationUs = 5_000_000L,
            titleOverlay = "EPISODE BARU",
        ),
        TemplatePreset(
            id = "cyberpunk-beat",
            name = "Beat Cyberpunk",
            category = "Reels",
            description = "Warna kontras neon siap disinkronkan ke penanda beat",
            aspect = AspectPreset.RATIO_9_16,
            filter = FilterPreset.CYBERPUNK,
            transition = TransitionKind.FLASH,
            clipDurationUs = 2_000_000L,
            titleOverlay = "NIGHT EDIT",
        ),
    )
}
