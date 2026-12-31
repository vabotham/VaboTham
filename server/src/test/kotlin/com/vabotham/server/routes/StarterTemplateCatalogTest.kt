package com.vabotham.server.routes

import com.vabotham.core.BoardTemplate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StarterTemplateCatalogTest {
    @Test
    fun negotiatesAcceptLanguageWithQualityAndFallbacks() {
        assertEquals("en", StarterTemplateCatalog.negotiateLocale(null))
        assertEquals("en", StarterTemplateCatalog.negotiateLocale(""))
        assertEquals("en", StarterTemplateCatalog.negotiateLocale("de-DE, nl;q=0.8"))
        assertEquals("es", StarterTemplateCatalog.negotiateLocale("es-MX,es;q=0.9,en;q=0.5"))
        assertEquals("ja", StarterTemplateCatalog.negotiateLocale("de;q=1.0, ja;q=0.8, en;q=0.5"))
        assertEquals("fr", StarterTemplateCatalog.negotiateLocale("fr-CA,fr;q=0.9"))
        assertEquals("bn", StarterTemplateCatalog.negotiateLocale("bn_BD"))
        assertEquals("hi", StarterTemplateCatalog.negotiateLocale("hi-IN"))
        assertEquals("th", StarterTemplateCatalog.negotiateLocale("th-TH"))
        assertEquals("pt-BR", StarterTemplateCatalog.negotiateLocale("pt-BR"))
        assertEquals("pt-BR", StarterTemplateCatalog.negotiateLocale("pt"))
        assertEquals("pt-BR", StarterTemplateCatalog.negotiateLocale("pt-BR-u-nu-latn"))
        assertEquals("en", StarterTemplateCatalog.negotiateLocale("pt-PT"))
        assertEquals("zh-CN", StarterTemplateCatalog.negotiateLocale("zh-CN"))
        assertEquals("zh-CN", StarterTemplateCatalog.negotiateLocale("zh-Hans"))
        assertEquals("zh-CN", StarterTemplateCatalog.negotiateLocale("zh-SG"))
        assertEquals("zh-CN", StarterTemplateCatalog.negotiateLocale("zh-Hans-SG"))
        assertEquals("en", StarterTemplateCatalog.negotiateLocale("zh-TW"))
        assertEquals("en", StarterTemplateCatalog.negotiateLocale("zh-TW-u-nu-latn"))
        assertEquals("en", StarterTemplateCatalog.negotiateLocale("zh-HK-x-private"))
        assertEquals("en", StarterTemplateCatalog.negotiateLocale("zh-Hant-HK"))
        assertEquals("en", StarterTemplateCatalog.negotiateLocale("zh-cmn-Hant"))
        assertEquals("en", StarterTemplateCatalog.negotiateLocale("zh-yue"))
        assertEquals("en", StarterTemplateCatalog.negotiateLocale("zh-yue-Hant"))
        assertEquals("en", StarterTemplateCatalog.negotiateLocale("zh-TW,zh;q=0.8"))
        assertEquals("en", StarterTemplateCatalog.negotiateLocale("pt-PT,pt;q=0.8"))
        assertEquals("en", StarterTemplateCatalog.negotiateLocale("es;q=NaN"))
        assertEquals("en", StarterTemplateCatalog.negotiateLocale("es;q=Infinity"))
        assertEquals("en", StarterTemplateCatalog.negotiateLocale("es;q=1.5"))
        assertEquals("en", StarterTemplateCatalog.negotiateLocale("es;q=-0.1"))
        assertEquals("fr", StarterTemplateCatalog.negotiateLocale("es;q=NaN, fr;q=0.9"))
        assertEquals("en", StarterTemplateCatalog.negotiateLocale("fr;q=0, es;q=0"))
        assertEquals("es", StarterTemplateCatalog.negotiateLocale("fr;q=0, es;q=0.5, en;q=0.4"))
        assertEquals("en", StarterTemplateCatalog.negotiateLocale("es;q=nope"))
        assertEquals("en", StarterTemplateCatalog.negotiateLocale("*"))
    }

    @Test
    fun allLocalesProvideAlignedStarterListsAndSamples() {
        data class Expected(
            val locale: String,
            val classic: List<String>,
            val weekly: List<String>,
            val routines: List<String>,
            val study: List<String>,
            val retro: List<String>,
        )

        val expected = listOf(
            Expected("en", listOf("To Do", "In Progress", "Done"), listOf("This week", "Today", "Done"), listOf("Morning", "Afternoon", "Evening", "Done"), listOf("To study", "Practicing", "Reviewed"), listOf("Start", "Stop", "Continue")),
            Expected("es", listOf("Por hacer", "En curso", "Hecho"), listOf("Esta semana", "Hoy", "Hecho"), listOf("Mañana", "Tarde", "Noche", "Hecho"), listOf("Por estudiar", "Practicando", "Repasado"), listOf("Empezar", "Parar", "Continuar")),
            Expected("zh-CN", listOf("待办", "进行中", "已完成"), listOf("本周", "今天", "已完成"), listOf("早晨", "下午", "晚上", "已完成"), listOf("待学习", "练习中", "已复习"), listOf("开始", "停止", "继续")),
            Expected("hi", listOf("करना है", "जारी है", "हो गया"), listOf("इस सप्ताह", "आज", "हो गया"), listOf("सुबह", "दोपहर", "शाम", "हो गया"), listOf("पढ़ना है", "अभ्यास जारी", "दोहराया गया"), listOf("शुरू करें", "रोकें", "जारी रखें")),
            Expected("fr", listOf("À faire", "En cours", "Terminé"), listOf("Cette semaine", "Aujourd’hui", "Terminé"), listOf("Matin", "Après-midi", "Soir", "Terminé"), listOf("À étudier", "En pratique", "Révisé"), listOf("Démarrer", "Arrêter", "Continuer")),
            Expected("pt-BR", listOf("A fazer", "Em andamento", "Concluído"), listOf("Esta semana", "Hoje", "Concluído"), listOf("Manhã", "Tarde", "Noite", "Concluído"), listOf("Para estudar", "Praticando", "Revisado"), listOf("Iniciar", "Parar", "Continuar")),
            Expected("th", listOf("ที่ต้องทำ", "กำลังทำ", "เสร็จแล้ว"), listOf("สัปดาห์นี้", "วันนี้", "เสร็จแล้ว"), listOf("เช้า", "บ่าย", "เย็น", "เสร็จแล้ว"), listOf("ที่จะอ่าน", "กำลังฝึก", "ทบทวนแล้ว"), listOf("เริ่ม", "หยุด", "ทำต่อ")),
            Expected("bn", listOf("করতে হবে", "চলছে", "সম্পন্ন"), listOf("এই সপ্তাহে", "আজ", "সম্পন্ন"), listOf("সকাল", "দুপুর", "সন্ধ্যা", "সম্পন্ন"), listOf("পড়তে হবে", "অনুশীলন চলছে", "রিভিশন শেষ"), listOf("শুরু", "থামান", "চালিয়ে যান")),
            Expected("ja", listOf("未着手", "進行中", "完了"), listOf("今週", "今日", "完了"), listOf("朝", "昼", "夜", "完了"), listOf("学習予定", "練習中", "復習済み"), listOf("開始", "停止", "継続")),
        )

        expected.forEach { entry ->
            val classicSpecs = StarterTemplateCatalog.laneSpecs(BoardTemplate.ClassicKanban, entry.locale)
            assertEquals(entry.classic, classicSpecs.map { it.name }, "${entry.locale} classic lists")
            assertEquals(listOf("inbox", "play", "check-circle"), classicSpecs.map { it.iconValue })
            assertEquals(listOf("builtin", "builtin", "builtin"), classicSpecs.map { it.iconKind })
            assertEquals(listOf(false, false, true), classicSpecs.map { it.isDone })

            val weeklySpecs = StarterTemplateCatalog.laneSpecs(BoardTemplate.WeeklyPlanner, entry.locale)
            assertEquals(entry.weekly, weeklySpecs.map { it.name }, "${entry.locale} weekly lists")
            assertEquals(listOf(false, false, true), weeklySpecs.map { it.isDone })

            val routineSpecs = StarterTemplateCatalog.laneSpecs(BoardTemplate.DailyRoutines, entry.locale)
            assertEquals(entry.routines, routineSpecs.map { it.name }, "${entry.locale} routine lists")
            assertEquals(listOf(false, false, false, true), routineSpecs.map { it.isDone })

            val studySpecs = StarterTemplateCatalog.laneSpecs(BoardTemplate.StudyLearning, entry.locale)
            assertEquals(entry.study, studySpecs.map { it.name }, "${entry.locale} study lists")
            assertEquals(listOf(false, false, true), studySpecs.map { it.isDone })

            val retroSpecs = StarterTemplateCatalog.laneSpecs(BoardTemplate.RetroStartStopContinue, entry.locale)
            assertEquals(entry.retro, retroSpecs.map { it.name }, "${entry.locale} retro lists")

            val classicSamples = StarterTemplateCatalog.samples(BoardTemplate.ClassicKanban, entry.locale)
            assertEquals(4, classicSamples.size, "${entry.locale} classic samples")
            assertTrue(classicSamples.first().title.startsWith("🚀"))
            assertTrue(
                classicSamples.first().title.contains(entry.classic[1]),
                "${entry.locale} welcome task should reference the localized in-progress list",
            )

            assertEquals(3, StarterTemplateCatalog.samples(BoardTemplate.WeeklyPlanner, entry.locale).size)
            assertEquals(4, StarterTemplateCatalog.samples(BoardTemplate.DailyRoutines, entry.locale).size)
            assertEquals(3, StarterTemplateCatalog.samples(BoardTemplate.StudyLearning, entry.locale).size)

            val retroSamples = StarterTemplateCatalog.samples(BoardTemplate.RetroStartStopContinue, entry.locale)
            assertEquals(3, retroSamples.size, "${entry.locale} retro samples")
            assertTrue(retroSamples.all { it.title.isNotBlank() && it.desc.isNotBlank() })

            // Ensure personal templates never leak software-engineering jargon.
            val allSampleText = (
                classicSamples +
                    StarterTemplateCatalog.samples(BoardTemplate.WeeklyPlanner, entry.locale) +
                    StarterTemplateCatalog.samples(BoardTemplate.DailyRoutines, entry.locale) +
                    StarterTemplateCatalog.samples(BoardTemplate.StudyLearning, entry.locale) +
                    retroSamples
                ).joinToString(" ") { "${it.title} ${it.desc}" }
            assertTrue(!allSampleText.contains("WIP", ignoreCase = true), "${entry.locale} leaked WIP")
            assertTrue(!allSampleText.contains("sprint", ignoreCase = true), "${entry.locale} leaked sprint")
            assertTrue(!allSampleText.contains("code review", ignoreCase = true), "${entry.locale} leaked code review")
            assertTrue(!allSampleText.contains("PRs"), "${entry.locale} leaked PRs")

            assertTrue(StarterTemplateCatalog.samples(BoardTemplate.Blank, entry.locale).isEmpty())
        }
    }
}
