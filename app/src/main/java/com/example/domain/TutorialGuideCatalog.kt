package com.example.domain

enum class TutorialSceneKind {
    INTRO,
    IMPORT_ASPECT,
    TIMELINE_EDIT,
    EFFECTS_AUDIO,
    TEMPLATES_STORY,
    EXPORT_4K,
}

data class TutorialChapter(
    val index: Int,
    val id: String,
    val shortTitle: String,
    val title: String,
    val headline: String,
    val subtitle: String,
    val steps: List<String>,
    val durationMs: Long,
    val accentHex: Long,
    val kind: TutorialSceneKind,
    val tip: String,
)

object TutorialGuideCatalog {
    const val UHD_4K_WIDTH = 3840
    const val UHD_4K_HEIGHT = 2160
    const val UHD_4K_FPS = 30
    const val UHD_4K_BITRATE_BPS = 32_000_000

    val chapters: List<TutorialChapter> = listOf(
        TutorialChapter(
            index = 0,
            id = "intro",
            shortTitle = "Pengenalan",
            title = "Kenalan dengan Dante Cut",
            headline = "DANTE CUT",
            subtitle = "Editor Video Studio 4K • Multi-Track • Tanpa Watermark",
            steps = listOf(
                "Dirancang cepat dan ringan di HP dengan tampilan studio gelap modern.",
                "Mendukung banyak layer sekaligus: video utama, overlay PiP, teks, musik, dan SFX.",
                "Semua pemrosesan dan ekspor 4K berjalan langsung di perangkat Anda.",
            ),
            durationMs = 5_500L,
            accentHex = 0xFF22D3EE,
            kind = TutorialSceneKind.INTRO,
            tip = "Seluruh proyek tersimpan otomatis di perangkat sehingga aman dilanjutkan kapan saja.",
        ),
        TutorialChapter(
            index = 1,
            id = "import-aspect",
            shortTitle = "Impor & Rasio",
            title = "Impor Media & Pilih Rasio",
            headline = "IMPOR & FORMAT",
            subtitle = "Video, Foto & Audio • 9:16 • 4:5 • 1:1 • 16:9",
            steps = listOf(
                "Ketuk tombol Proyek Baru di Beranda lalu pilih satu atau banyak video/foto dari galeri.",
                "Tambahkan musik latar atau rekaman suara kapan saja dari track Audio.",
                "Ubah rasio kanvas sesuai platform: 9:16 untuk Reels/TikTok, 4:5 Feed, 1:1, atau 16:9 YouTube.",
            ),
            durationMs = 6_000L,
            accentHex = 0xFF38BDF8,
            kind = TutorialSceneKind.IMPORT_ASPECT,
            tip = "Gunakan klip asli resolusi tinggi agar hasil ekspor 4K tetap tajam dan jernih.",
        ),
        TutorialChapter(
            index = 2,
            id = "timeline-edit",
            shortTitle = "Timeline",
            title = "Potong, Susun & Keyframe",
            headline = "EDIT TIMELINE PRO",
            subtitle = "Split Presisi • Trim • Snap Magnetik • Keyframe Halus",
            steps = listOf(
                "Geser playhead ke momen yang ingin dipotong lalu tekan Pisah (Split) untuk membagi klip.",
                "Tarik tepi klip untuk memangkas (Trim) atau aktifkan Snap agar klip menempel rapi.",
                "Tambahkan Keyframe di skala, posisi, rotasi, atau opasitas untuk membuat animasi bergerak mulus.",
            ),
            durationMs = 6_500L,
            accentHex = 0xFFF59E0B,
            kind = TutorialSceneKind.TIMELINE_EDIT,
            tip = "Gunakan Undo/Redo di bilah atas kapan saja jika ingin mencoba variasi potongan baru.",
        ),
        TutorialChapter(
            index = 3,
            id = "effects-audio",
            shortTitle = "Efek & Audio",
            title = "Color Grading, Chroma Key & Audio Pro",
            headline = "EFEK & SUARA STUDIO",
            subtitle = "Filter Film • Hapus Green Screen • EQ 5-Band • Auto Caption",
            steps = listOf(
                "Pilih filter Sinematik, Teal-Amber, Golden, atau atur kecerahan, kontras, dan saturasi.",
                "Aktifkan Chroma Key pada klip overlay untuk menghapus layar hijau/biru secara bersih.",
                "Haluskan suara lewat Mastering EQ 5-band, Isolasi Vokal, efek audio, atau buat teks otomatis.",
            ),
            durationMs = 6_500L,
            accentHex = 0xFF34D399,
            kind = TutorialSceneKind.EFFECTS_AUDIO,
            tip = "Gunakan Speed Ramp pada klip aksi agar gerakan cepat–lambat terasa dramatis.",
        ),
        TutorialChapter(
            index = 4,
            id = "templates-story",
            shortTitle = "Template",
            title = "Template Cerita & Musik Otomatis",
            headline = "TEMPLATE BERMAKNA",
            subtitle = "Alur 3 Babak • Caption Tiap Adegan • Musik & SFX Reverb",
            steps = listOf(
                "Buka tab Template lalu pilih preset yang sesuai suasana cerita Anda.",
                "Durasi tiap klip diatur dinamis (pembuka → bangun → puncak → penutup), bukan monoton.",
                "Musik latar ber-reverb, efek suara transisi, dan narasi tiap adegan langsung terpasang dan bisa diedit.",
            ),
            durationMs = 6_000L,
            accentHex = 0xFFF472B6,
            kind = TutorialSceneKind.TEMPLATES_STORY,
            tip = "Tekan Coba Contoh di kartu template untuk langsung melihat seluruh layer di timeline.",
        ),
        TutorialChapter(
            index = 5,
            id = "export-4k",
            shortTitle = "Ekspor 4K",
            title = "Ekspor 4K Ultra HD & Bagikan",
            headline = "EKSPOR 4K ULTRA HD",
            subtitle = "H.264 / HEVC • 3840×2160 • Simpan ke Movies/DanteCut",
            steps = listOf(
                "Ketuk tombol Ekspor di kanan atas editor lalu pilih kualitas 1080p Full HD atau 4K Ultra HD.",
                "Pilih codec H.264 (kompatibel luas) atau HEVC (ukuran file lebih hemat).",
                "Tunggu bilah progres mencapai 100% — video otomatis tersimpan ke Galeri Movies/DanteCut.",
            ),
            durationMs = 6_000L,
            accentHex = 0xFFA78BFA,
            kind = TutorialSceneKind.EXPORT_4K,
            tip = "Biarkan layar tetap terbuka saat render 4K berlangsung agar proses berjalan optimal.",
        ),
    )

    val totalDurationMs: Long
        get() = chapters.sumOf { it.durationMs }

    fun chapterAt(globalMs: Long): Pair<TutorialChapter, Float> {
        val clamped = globalMs.coerceIn(0L, (totalDurationMs - 1L).coerceAtLeast(0L))
        var acc = 0L
        for (ch in chapters) {
            val end = acc + ch.durationMs
            if (clamped < end) {
                val localP = ((clamped - acc).toFloat() / ch.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
                return ch to localP
            }
            acc = end
        }
        return chapters.last() to 1f
    }

    fun startMsOf(chapterIndex: Int): Long {
        val safe = chapterIndex.coerceIn(0, chapters.lastIndex)
        var acc = 0L
        for (i in 0 until safe) acc += chapters[i].durationMs
        return acc
    }
}
