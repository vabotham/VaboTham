package com.vabotham.server.routes

import com.vabotham.core.BoardTemplate
import com.vabotham.core.BoardTemplateLanes
import com.vabotham.core.TemplateLaneSpec

data class StarterSample(
    val laneIdx: Int,
    val title: String,
    val desc: String,
)

data class StarterTemplateContent(
    val classicLanes: List<String>,
    val weeklyPlannerLanes: List<String>,
    val dailyRoutinesLanes: List<String>,
    val studyLearningLanes: List<String>,
    val retroLanes: List<String>,
    val classicSamples: List<StarterSample>,
    val weeklyPlannerSamples: List<StarterSample>,
    val dailyRoutinesSamples: List<StarterSample>,
    val studyLearningSamples: List<StarterSample>,
    val retroSamples: List<StarterSample>,
)

/**
 * Localized starter board list names and sample tasks for `POST /boards` selected via
 * `Accept-Language`. Only template starter content is localized; the user's board name and
 * imported/custom content are never translated. Unsupported or missing headers fall back to
 * English.
 */
object StarterTemplateCatalog {
    private const val DEFAULT_LOCALE = "en"

    private val contentByLocale: Map<String, StarterTemplateContent> = mapOf(
        "en" to StarterTemplateContent(
            classicLanes = listOf("To Do", "In Progress", "Done"),
            weeklyPlannerLanes = listOf("This week", "Today", "Done"),
            dailyRoutinesLanes = listOf("Morning", "Afternoon", "Evening", "Done"),
            studyLearningLanes = listOf("To study", "Practicing", "Reviewed"),
            retroLanes = listOf("Start", "Stop", "Continue"),
            classicSamples = listOf(
                StarterSample(0, "🚀 Welcome! Drag me to In Progress", "Drag tasks between lists or open any task to edit notes, tags, or reminders."),
                StarterSample(0, "Add a checklist & due date", "Break tasks into small steps and set a reminder so nothing slips."),
                StarterSample(1, "Focus on one task at a time", "Set a task limit in list options to keep your day manageable."),
                StarterSample(2, "Move completed tasks here", "Tasks in a Done list automatically show a green checkmark."),
            ),
            weeklyPlannerSamples = listOf(
                StarterSample(0, "Plan top 3 priorities", "Pick the few tasks that will make this week feel successful."),
                StarterSample(1, "Finish your main task first", "Start a focus timer when you're ready to dive in."),
                StarterSample(2, "Review what you completed", "Celebrate small wins and carry over only what still matters."),
            ),
            dailyRoutinesSamples = listOf(
                StarterSample(0, "10-minute morning plan", "Check today's Agenda and pick one priority task."),
                StarterSample(1, "Midday reset & water break", "Step away briefly, stretch, and update what's in progress."),
                StarterSample(2, "Quick evening tidy-up", "Write down tomorrow's first task so your morning starts smoothly."),
                StarterSample(3, "Routine completed", "Set repeating reminders so daily habits stay effortless."),
            ),
            studyLearningSamples = listOf(
                StarterSample(0, "Read chapter 1 & take notes", "Keep key questions and summaries right inside the task."),
                StarterSample(1, "Practice with a 25-min focus session", "Use the focus timer to stay present without distractions."),
                StarterSample(2, "Review notes from memory", "Move topics here once you can explain them clearly."),
            ),
            retroSamples = listOf(
                StarterSample(0, "15-minute morning walk", "Example habit you want to start trying this week."),
                StarterSample(1, "Late-night phone scrolling", "Example habit you want to do less of."),
                StarterSample(2, "Reading before bed", "Example habit that is already going well."),
            ),
        ),
        "es" to StarterTemplateContent(
            classicLanes = listOf("Por hacer", "En curso", "Hecho"),
            weeklyPlannerLanes = listOf("Esta semana", "Hoy", "Hecho"),
            dailyRoutinesLanes = listOf("Mañana", "Tarde", "Noche", "Hecho"),
            studyLearningLanes = listOf("Por estudiar", "Practicando", "Repasado"),
            retroLanes = listOf("Empezar", "Parar", "Continuar"),
            classicSamples = listOf(
                StarterSample(0, "🚀 ¡Bienvenido! Arrástrame a En curso", "Arrastra tareas entre listas o abre cualquier tarea para editar notas, etiquetas o recordatorios."),
                StarterSample(0, "Añade una lista de verificación y fecha límite", "Divide las tareas en pasos pequeños y pon un recordatorio para no olvidar nada."),
                StarterSample(1, "Concéntrate en una tarea a la vez", "Define un límite de tareas en las opciones de la lista para mantener el día manejable."),
                StarterSample(2, "Mueve aquí las tareas completadas", "Las tareas en una lista Hecho muestran automáticamente una marca verde."),
            ),
            weeklyPlannerSamples = listOf(
                StarterSample(0, "Planifica tus 3 prioridades", "Elige las pocas tareas que harán que esta semana sea un éxito."),
                StarterSample(1, "Termina primero tu tarea principal", "Inicia un temporizador de enfoque cuando estés listo."),
                StarterSample(2, "Revisa lo que completaste", "Celebra los pequeños avances y conserva solo lo importante."),
            ),
            dailyRoutinesSamples = listOf(
                StarterSample(0, "Plan de 10 minutos por la mañana", "Revisa tu Agenda de hoy y elige una prioridad."),
                StarterSample(1, "Pausa de agua y descanso", "Aléjate un momento, estírate y actualiza tu progreso."),
                StarterSample(2, "Cierre rápido de la noche", "Anota la primera tarea de mañana para empezar con buen pie."),
                StarterSample(3, "Rutina completada", "Usa recordatorios repetitivos para mantener tus hábitos diarios."),
            ),
            studyLearningSamples = listOf(
                StarterSample(0, "Leer el capítulo 1 y tomar notas", "Guarda tus preguntas y resúmenes dentro de la tarea."),
                StarterSample(1, "Practicar con una sesión de 25 min", "Usa el temporizador para estudiar sin distracciones."),
                StarterSample(2, "Repasar las notas de memoria", "Mueve los temas aquí cuando puedas explicarlos con claridad."),
            ),
            retroSamples = listOf(
                StarterSample(0, "Paseo de 15 minutos por la mañana", "Ejemplo de hábito que quieres empezar esta semana."),
                StarterSample(1, "Revisar el teléfono tarde por la noche", "Ejemplo de hábito que quieres dejar de hacer."),
                StarterSample(2, "Leer antes de dormir", "Ejemplo de hábito que ya te funciona bien."),
            ),
        ),
        "zh-CN" to StarterTemplateContent(
            classicLanes = listOf("待办", "进行中", "已完成"),
            weeklyPlannerLanes = listOf("本周", "今天", "已完成"),
            dailyRoutinesLanes = listOf("早晨", "下午", "晚上", "已完成"),
            studyLearningLanes = listOf("待学习", "练习中", "已复习"),
            retroLanes = listOf("开始", "停止", "继续"),
            classicSamples = listOf(
                StarterSample(0, "🚀 欢迎！把我拖到「进行中」", "在列表之间拖动任务，或打开任意任务编辑备注、标签或提醒。"),
                StarterSample(0, "添加清单和截止日期", "把任务拆成小步骤并设置提醒，避免遗漏。"),
                StarterSample(1, "一次专注于一项任务", "在列表选项中设置任务上限，让每天保持轻松可控。"),
                StarterSample(2, "把已完成的任务移到这里", "「已完成」列表中的任务会自动显示绿色对勾。"),
            ),
            weeklyPlannerSamples = listOf(
                StarterSample(0, "规划本周最重要的 3 件事", "选出真正能推动本周进展的几项任务。"),
                StarterSample(1, "先完成最重要的任务", "准备好后启动专注计时器，全身心投入。"),
                StarterSample(2, "回顾已完成的内容", "肯定每一个小进步，只保留仍然重要的事项。"),
            ),
            dailyRoutinesSamples = listOf(
                StarterSample(0, "10 分钟晨间计划", "查看今天的日程，选出一项优先任务。"),
                StarterSample(1, "午间喝水休息", "短暂起身活动一下，更新当前进展。"),
                StarterSample(2, "晚间快速整理", "写下明天的第一项任务，让明天顺利开始。"),
                StarterSample(3, "已完成日常习惯", "设置重复提醒，让好习惯自然坚持。"),
            ),
            studyLearningSamples = listOf(
                StarterSample(0, "阅读第 1 章并记笔记", "把关键问题和总结直接写进任务里。"),
                StarterSample(1, "进行一次 25 分钟专注练习", "用专注计时器避免干扰，高效练习。"),
                StarterSample(2, "合上书回顾重点", "当你能清晰复述时，就把主题移到这里。"),
            ),
            retroSamples = listOf(
                StarterSample(0, "早晨散步 15 分钟", "本周想开始尝试的示例习惯。"),
                StarterSample(1, "睡前刷手机", "想减少的示例习惯。"),
                StarterSample(2, "睡前阅读", "已经在坚持且效果不错的示例习惯。"),
            ),
        ),
        "hi" to StarterTemplateContent(
            classicLanes = listOf("करना है", "जारी है", "हो गया"),
            weeklyPlannerLanes = listOf("इस सप्ताह", "आज", "हो गया"),
            dailyRoutinesLanes = listOf("सुबह", "दोपहर", "शाम", "हो गया"),
            studyLearningLanes = listOf("पढ़ना है", "अभ्यास जारी", "दोहराया गया"),
            retroLanes = listOf("शुरू करें", "रोकें", "जारी रखें"),
            classicSamples = listOf(
                StarterSample(0, "🚀 स्वागत है! मुझे 'जारी है' में खींचें", "सूचियों के बीच कार्य खींचें या नोट्स, टैग और रिमाइंडर बदलने के लिए कोई भी कार्य खोलें।"),
                StarterSample(0, "चेकलिस्ट और अंतिम तिथि जोड़ें", "कामों को छोटे चरणों में बाँटें और रिमाइंडर लगाएँ ताकि कुछ छूटे नहीं।"),
                StarterSample(1, "एक समय पर एक काम पर फ़ोकस करें", "दिन को संतुलित रखने के लिए सूची विकल्पों में कार्य सीमा तय करें।"),
                StarterSample(2, "पूरे हुए काम यहाँ ले जाएँ", "'हो गया' सूची के कार्यों पर अपने आप हरा चेकमार्क दिखता है।"),
            ),
            weeklyPlannerSamples = listOf(
                StarterSample(0, "सप्ताह की 3 मुख्य प्राथमिकताएँ तय करें", "उन कुछ कामों को चुनें जो इस सप्ताह को सफल बनाएँ।"),
                StarterSample(1, "पहले सबसे ज़रूरी काम पूरा करें", "तैयार होने पर फ़ोकस टाइमर शुरू करें।"),
                StarterSample(2, "पूरे हुए कामों की समीक्षा करें", "छोटी जीत का जश्न मनाएँ और केवल ज़रूरी काम आगे रखें।"),
            ),
            dailyRoutinesSamples = listOf(
                StarterSample(0, "सुबह की 10 मिनट की योजना", "आज का एजेंडा देखें और एक प्रमुख कार्य चुनें।"),
                StarterSample(1, "दोपहर का छोटा विराम और पानी", "थोड़ा टहलें, आराम करें और प्रगति अपडेट करें।"),
                StarterSample(2, "शाम को त्वरित समेटना", "कल का पहला काम लिख लें ताकि सुबह अच्छी शुरुआत हो।"),
                StarterSample(3, "दिनचर्या पूरी हुई", "रोज़ की आदतों के लिए दोहराए जाने वाले रिमाइंडर लगाएँ।"),
            ),
            studyLearningSamples = listOf(
                StarterSample(0, "अध्याय 1 पढ़ें और नोट्स बनाएँ", "ज़रूरी सवाल और सारांश सीधे कार्य के अंदर लिखें।"),
                StarterSample(1, "25 मिनट के फ़ोकस सत्र में अभ्यास करें", "बिना ध्यान भटके पढ़ने के लिए फ़ोकस टाइमर का उपयोग करें।"),
                StarterSample(2, "याद करके नोट्स दोहराएँ", "जब कोई विषय साफ़ समझा सकें तो उसे यहाँ रखें।"),
            ),
            retroSamples = listOf(
                StarterSample(0, "सुबह 15 मिनट टहलना", "एक आदत जिसे आप इस सप्ताह शुरू करना चाहते हैं।"),
                StarterSample(1, "रात को देर तक फ़ोन चलाना", "एक आदत जिसे आप कम करना चाहते हैं।"),
                StarterSample(2, "सोने से पहले पढ़ना", "एक आदत जो पहले से अच्छी चल रही है।"),
            ),
        ),
        "fr" to StarterTemplateContent(
            classicLanes = listOf("À faire", "En cours", "Terminé"),
            weeklyPlannerLanes = listOf("Cette semaine", "Aujourd’hui", "Terminé"),
            dailyRoutinesLanes = listOf("Matin", "Après-midi", "Soir", "Terminé"),
            studyLearningLanes = listOf("À étudier", "En pratique", "Révisé"),
            retroLanes = listOf("Démarrer", "Arrêter", "Continuer"),
            classicSamples = listOf(
                StarterSample(0, "🚀 Bienvenue ! Glissez-moi vers En cours", "Glissez les tâches entre les listes ou ouvrez une tâche pour modifier les notes, les étiquettes ou les rappels."),
                StarterSample(0, "Ajoutez une liste de contrôle et une échéance", "Découpez les tâches en petites étapes et ajoutez un rappel pour ne rien oublier."),
                StarterSample(1, "Concentrez-vous sur une tâche à la fois", "Définissez une limite de tâches dans les options de la liste pour garder un rythme régulier."),
                StarterSample(2, "Déplacez ici les tâches terminées", "Les tâches d’une liste Terminé affichent automatiquement une coche verte."),
            ),
            weeklyPlannerSamples = listOf(
                StarterSample(0, "Planifier vos 3 priorités", "Choisissez les quelques tâches qui feront réussir votre semaine."),
                StarterSample(1, "Terminer la tâche principale d’abord", "Lancez le minuteur de concentration quand vous êtes prêt."),
                StarterSample(2, "Faire le point sur ce qui est fait", "Célébrez les petites victoires et ne gardez que l’essentiel."),
            ),
            dailyRoutinesSamples = listOf(
                StarterSample(0, "Plan du matin (10 min)", "Consultez votre Agenda du jour et choisissez une priorité."),
                StarterSample(1, "Pause de midi et hydratation", "Faites une courte pause et mettez à jour votre avancement."),
                StarterSample(2, "Bilan rapide du soir", "Notez la première tâche de demain pour commencer du bon pied."),
                StarterSample(3, "Routine terminée", "Ajoutez des rappels récurrents pour garder vos habitudes sans effort."),
            ),
            studyLearningSamples = listOf(
                StarterSample(0, "Lire le chapitre 1 et prendre des notes", "Gardez vos questions et résumés directement dans la tâche."),
                StarterSample(1, "Pratiquer pendant 25 min de concentration", "Utilisez le minuteur pour avancer sans distractions."),
                StarterSample(2, "Réviser les notes de mémoire", "Déplacez un sujet ici dès que vous savez l’expliquer clairement."),
            ),
            retroSamples = listOf(
                StarterSample(0, "Marche de 15 minutes le matin", "Exemple d’habitude à commencer cette semaine."),
                StarterSample(1, "Regarder le téléphone tard le soir", "Exemple d’habitude à réduire."),
                StarterSample(2, "Lire avant de dormir", "Exemple d’habitude qui fonctionne déjà bien."),
            ),
        ),
        "pt-BR" to StarterTemplateContent(
            classicLanes = listOf("A fazer", "Em andamento", "Concluído"),
            weeklyPlannerLanes = listOf("Esta semana", "Hoje", "Concluído"),
            dailyRoutinesLanes = listOf("Manhã", "Tarde", "Noite", "Concluído"),
            studyLearningLanes = listOf("Para estudar", "Praticando", "Revisado"),
            retroLanes = listOf("Iniciar", "Parar", "Continuar"),
            classicSamples = listOf(
                StarterSample(0, "🚀 Boas-vindas! Arraste-me para Em andamento", "Arraste tarefas entre listas ou abra qualquer tarefa para editar notas, etiquetas ou lembretes."),
                StarterSample(0, "Adicione uma lista de verificação e um prazo", "Divida as tarefas em pequenos passos e defina um lembrete para nada escapar."),
                StarterSample(1, "Foque em uma tarefa por vez", "Defina um limite de tarefas nas opções da lista para manter o dia organizado."),
                StarterSample(2, "Mova as tarefas concluídas para cá", "Tarefas em uma lista Concluído exibem automaticamente um visto verde."),
            ),
            weeklyPlannerSamples = listOf(
                StarterSample(0, "Planejar suas 3 prioridades", "Escolha as poucas tarefas que vão fazer esta semana valer a pena."),
                StarterSample(1, "Começar pela tarefa principal", "Inicie o cronômetro de foco quando estiver pronto."),
                StarterSample(2, "Revisar o que você concluiu", "Celebre pequenas vitórias e leve adiante só o que importa."),
            ),
            dailyRoutinesSamples = listOf(
                StarterSample(0, "Planejamento matinal de 10 min", "Veja sua Agenda de hoje e escolha uma prioridade."),
                StarterSample(1, "Pausa do meio-dia e água", "Afaste-se um pouco, alongue-se e atualize o andamento."),
                StarterSample(2, "Organização rápida à noite", "Anote a primeira tarefa de amanhã para começar bem o dia."),
                StarterSample(3, "Rotina concluída", "Configure lembretes repetitivos para manter seus hábitos no dia a dia."),
            ),
            studyLearningSamples = listOf(
                StarterSample(0, "Ler o capítulo 1 e fazer anotações", "Guarde dúvidas e resumos dentro da própria tarefa."),
                StarterSample(1, "Praticar com uma sessão de 25 min", "Use o cronômetro de foco para estudar sem distrações."),
                StarterSample(2, "Revisar as notas de cabeça", "Mova os assuntos para cá quando conseguir explicá-los bem."),
            ),
            retroSamples = listOf(
                StarterSample(0, "Caminhada de 15 minutos pela manhã", "Exemplo de hábito para começar nesta semana."),
                StarterSample(1, "Rolar o celular tarde da noite", "Exemplo de hábito para reduzir."),
                StarterSample(2, "Ler antes de dormir", "Exemplo de hábito que já está dando certo."),
            ),
        ),
        "th" to StarterTemplateContent(
            classicLanes = listOf("ที่ต้องทำ", "กำลังทำ", "เสร็จแล้ว"),
            weeklyPlannerLanes = listOf("สัปดาห์นี้", "วันนี้", "เสร็จแล้ว"),
            dailyRoutinesLanes = listOf("เช้า", "บ่าย", "เย็น", "เสร็จแล้ว"),
            studyLearningLanes = listOf("ที่จะอ่าน", "กำลังฝึก", "ทบทวนแล้ว"),
            retroLanes = listOf("เริ่ม", "หยุด", "ทำต่อ"),
            classicSamples = listOf(
                StarterSample(0, "🚀 ยินดีต้อนรับ! ลากฉันไปที่กำลังทำ", "ลากงานระหว่างรายการ หรือเปิดงานใดก็ได้เพื่อแก้ไขบันทึก แท็ก หรือการเตือน"),
                StarterSample(0, "ลองเพิ่มรายการย่อยและวันครบกำหนด", "แบ่งงานเป็นขั้นตอนเล็ก ๆ และตั้งการเตือนเพื่อไม่ให้ลืม"),
                StarterSample(1, "โฟกัสทีละงาน", "ตั้งขีดจำกัดงานในตัวเลือกรายการเพื่อให้วันของคุณจัดการได้สบาย"),
                StarterSample(2, "ย้ายงานที่เสร็จแล้วมาที่นี่", "งานในรายการเสร็จแล้วจะแสดงเครื่องหมายถูกสีเขียวอัตโนมัติ"),
            ),
            weeklyPlannerSamples = listOf(
                StarterSample(0, "วางแผน 3 เรื่องสำคัญที่สุด", "เลือกไม่กี่งานที่จะทำให้สัปดาห์นี้สำเร็จตามเป้าหมาย"),
                StarterSample(1, "เริ่มจากงานหลักก่อน", "เริ่มตัวจับเวลาโฟกัสเมื่อคุณพร้อมลุยงานนั้น"),
                StarterSample(2, "ทบทวนสิ่งที่ทำสำเร็จ", "ชื่นชมความก้าวหน้าเล็ก ๆ และเก็บไว้เฉพาะเรื่องที่ยังสำคัญ"),
            ),
            dailyRoutinesSamples = listOf(
                StarterSample(0, "วางแผนตอนเช้า 10 นาที", "ดูแผนวันนี้และเลือกงานสำคัญ 1 อย่าง"),
                StarterSample(1, "พักดื่มน้ำช่วงกลางวัน", "ลุกพักสั้น ๆ ยืดเหยียด และอัปเดตงานที่ทำอยู่"),
                StarterSample(2, "สรุปงานสั้น ๆ ตอนเย็น", "จดงานแรกของพรุ่งนี้เพื่อให้เริ่มต้นเช้าได้อย่างราบรื่น"),
                StarterSample(3, "ทำกิจวัตรเสร็จแล้ว", "ตั้งการเตือนซ้ำเพื่อรักษานิสัยประจำวันได้ง่ายขึ้น"),
            ),
            studyLearningSamples = listOf(
                StarterSample(0, "อ่านบทที่ 1 และจดบันทึก", "เก็บคำถามสำคัญและสรุปไว้ในงานเดียวกัน"),
                StarterSample(1, "ฝึกด้วยเซสชันโฟกัส 25 นาที", "ใช้ตัวจับเวลาโฟกัสเพื่อเรียนรู้โดยไม่เสียสมาธิ"),
                StarterSample(2, "ทบทวนจากความเข้าใจ", "ย้ายหัวข้อมาที่นี่เมื่อคุณอธิบายให้เข้าใจง่าย ๆ ได้แล้ว"),
            ),
            retroSamples = listOf(
                StarterSample(0, "เดินเล่นตอนเช้า 15 นาที", "ตัวอย่างนิสัยที่อยากเริ่มลองในสัปดาห์นี้"),
                StarterSample(1, "เล่นมือถือก่อนนอนดึก ๆ", "ตัวอย่างนิสัยที่อยากลดลง"),
                StarterSample(2, "อ่านหนังสือก่อนนอน", "ตัวอย่างนิสัยที่ทำได้ดีอยู่แล้ว"),
            ),
        ),
        "bn" to StarterTemplateContent(
            classicLanes = listOf("করতে হবে", "চলছে", "সম্পন্ন"),
            weeklyPlannerLanes = listOf("এই সপ্তাহে", "আজ", "সম্পন্ন"),
            dailyRoutinesLanes = listOf("সকাল", "দুপুর", "সন্ধ্যা", "সম্পন্ন"),
            studyLearningLanes = listOf("পড়তে হবে", "অনুশীলন চলছে", "রিভিশন শেষ"),
            retroLanes = listOf("শুরু", "থামান", "চালিয়ে যান"),
            classicSamples = listOf(
                StarterSample(0, "🚀 স্বাগতম! আমাকে 'চলছে'-তে টেনে আনুন", "তালিকার মধ্যে কাজ টেনে আনুন বা নোট, ট্যাগ ও রিমাইন্ডার সম্পাদনা করতে যেকোনো কাজ খুলুন।"),
                StarterSample(0, "চেকলিস্ট ও শেষ তারিখ যোগ করুন", "কাজগুলোকে ছোট ধাপে ভাগ করুন এবং রিমাইন্ডার দিন যাতে কিছু বাদ না পড়ে।"),
                StarterSample(1, "একবারে একটি কাজেই ফোকাস করুন", "দিনটি সহজ রাখতে তালিকার বিকল্পে কাজের সীমা ঠিক করুন।"),
                StarterSample(2, "শেষ হওয়া কাজ এখানে আনুন", "'সম্পন্ন' তালিকার কাজে স্বয়ংক্রিয়ভাবে সবুজ টিক দেখায়।"),
            ),
            weeklyPlannerSamples = listOf(
                StarterSample(0, "সপ্তাহের ৩টি প্রধান অগ্রাধিকার ঠিক করুন", "এই সপ্তাহকে সফল করতে সবচেয়ে জরুরি কয়েকটি কাজ বেছে নিন।"),
                StarterSample(1, "মূল কাজটি আগে শেষ করুন", "প্রস্তুত হলে ফোকাস টাইমার চালু করুন।"),
                StarterSample(2, "কী কী সম্পন্ন হয়েছে দেখুন", "ছোট সাফল্য উদযাপন করুন এবং শুধু জরুরি কাজগুলো রাখুন।"),
            ),
            dailyRoutinesSamples = listOf(
                StarterSample(0, "সকালের ১০ মিনিটের পরিকল্পনা", "আজকের সূচি দেখুন এবং একটি প্রধান কাজ বেছে নিন।"),
                StarterSample(1, "দুপুরে একটু বিরতি ও পানি", "অল্প বিরতি নিন এবং কাজের অগ্রগতি আপডেট করুন।"),
                StarterSample(2, "সন্ধ্যায় সংক্ষিপ্ত গোছানো", "আগামীকালের প্রথম কাজটি লিখে রাখুন যাতে সকালটা ভালোভাবে শুরু হয়।"),
                StarterSample(3, "রুটিন সম্পন্ন", "দৈনন্দিন অভ্যাস ধরে রাখতে পুনরাবৃত্ত রিমাইন্ডার ব্যবহার করুন।"),
            ),
            studyLearningSamples = listOf(
                StarterSample(0, "অধ্যায় ১ পড়ুন ও নোট লিখুন", "গুরুত্বপূর্ণ প্রশ্ন ও সারাংশ এই কাজের ভেতরেই রাখুন।"),
                StarterSample(1, "২৫ মিনিটের ফোকাস সেশনে অনুশীলন করুন", "মনোযোগ ধরে রাখতে ফোকাস টাইমার ব্যবহার করুন।"),
                StarterSample(2, "স্মৃতি থেকে নোট রিভিশন দিন", "স্পষ্টভাবে বোঝাতে পারলে বিষয়টি এখানে সরিয়ে আনুন।"),
            ),
            retroSamples = listOf(
                StarterSample(0, "সকালে ১৫ মিনিট হাঁটা", "এই সপ্তাহে শুরু করতে চান এমন একটি অভ্যাস।"),
                StarterSample(1, "গভীর রাতে ফোন স্ক্রল করা", "কমাতে চান এমন একটি অভ্যাস।"),
                StarterSample(2, "ঘুমানোর আগে পড়া", "যে অভ্যাসটি ইতোমধ্যে ভালো চলছে।"),
            ),
        ),
        "ja" to StarterTemplateContent(
            classicLanes = listOf("未着手", "進行中", "完了"),
            weeklyPlannerLanes = listOf("今週", "今日", "完了"),
            dailyRoutinesLanes = listOf("朝", "昼", "夜", "完了"),
            studyLearningLanes = listOf("学習予定", "練習中", "復習済み"),
            retroLanes = listOf("開始", "停止", "継続"),
            classicSamples = listOf(
                StarterSample(0, "🚀 ようこそ！「進行中」へドラッグしてください", "リスト間でタスクをドラッグするか、タスクを開いてメモ・タグ・リマインダーを編集できます。"),
                StarterSample(0, "チェックリストと期限を追加", "タスクを小さな手順に分け、リマインダーを設定すると忘れずに進められます。"),
                StarterSample(1, "一度に1つのタスクに集中", "リストの設定でタスク上限を決めて、無理のないペースを保ちましょう。"),
                StarterSample(2, "完了したタスクはここへ", "完了リストのタスクには自動で緑のチェックマークが表示されます。"),
            ),
            weeklyPlannerSamples = listOf(
                StarterSample(0, "今週の最優先タスクを3つ決める", "今週を充実させる大切なタスクだけを選びましょう。"),
                StarterSample(1, "まずは一番大事なタスクから", "準備ができたら集中タイマーをスタートします。"),
                StarterSample(2, "完了したことを振り返る", "小さな前進を認め、必要なものだけ残しましょう。"),
            ),
            dailyRoutinesSamples = listOf(
                StarterSample(0, "朝の10分プランニング", "今日の予定を確認し、優先タスクを1つ決めます。"),
                StarterSample(1, "昼のリフレッシュと水分補給", "少し休んで進捗を更新しましょう。"),
                StarterSample(2, "夜のちょっとした整理", "明日の最初のタスクをメモして、朝をスムーズに始めましょう。"),
                StarterSample(3, "ルーティン完了", "繰り返しリマインダーで毎日の習慣を続けやすくなります。"),
            ),
            studyLearningSamples = listOf(
                StarterSample(0, "第1章を読んでメモを取る", "疑問点や要約をタスクの中にまとめておけます。"),
                StarterSample(1, "25分の集中セッションで練習", "集中タイマーで気が散らずに取り組めます。"),
                StarterSample(2, "何も見ずに内容を復習", "自分の言葉で説明できるようになったらここへ移動します。"),
            ),
            retroSamples = listOf(
                StarterSample(0, "朝の15分散歩", "今週から試したい習慣の例。"),
                StarterSample(1, "寝る前のだらだらスマホ", "減らしたい習慣の例。"),
                StarterSample(2, "寝る前の読書", "うまく続いている習慣の例。"),
            ),
        ),
    )

    private val supportedByLowerTag: Map<String, String> = contentByLocale.keys.associateBy { it.lowercase() }

    fun negotiateLocale(acceptLanguage: String?): String {
        if (acceptLanguage.isNullOrBlank()) return DEFAULT_LOCALE
        val candidates = acceptLanguage.split(',').mapNotNull { part ->
            val segments = part.trim().split(';')
            val tag = segments.firstOrNull()?.trim().orEmpty()
            if (tag.isEmpty()) return@mapNotNull null
            var quality = 1.0
            for (segment in segments.drop(1)) {
                val trimmed = segment.trim()
                if (trimmed.startsWith("q=", ignoreCase = true)) {
                    val parsed = trimmed.substring(2).trim().toDoubleOrNull()
                    if (parsed == null || !parsed.isFinite() || parsed <= 0.0 || parsed > 1.0) {
                        return@mapNotNull null
                    }
                    quality = parsed
                }
            }
            tag to quality
        }.sortedByDescending { it.second }
        val excludedLanguages = mutableSetOf<String>()
        for ((tag, _) in candidates) {
            val normalized = tag.trim().replace('_', '-').lowercase()
            excludedLanguageForSpecificLocale(normalized)?.let { language ->
                excludedLanguages += language
                continue
            }
            val language = normalized.substringBefore('-')
            // An earlier unsupported regional variant (zh-TW / pt-PT) must not silently
            // fall back to the generic zh -> zh-CN or pt -> pt-BR mapping if it appears later.
            if (!normalized.contains('-') && language in excludedLanguages) continue
            matchSupportedLocale(tag)?.let { return it }
        }
        return DEFAULT_LOCALE
    }

    private fun excludedLanguageForSpecificLocale(tag: String): String? {
        if (tag.isEmpty() || tag == "*" || !tag.contains('-')) return null
        val language = tag.substringBefore('-')
        val subtags = tag.split('-')
        return when (language) {
            "zh" -> {
                val traditional = "hant" in subtags ||
                    "tw" in subtags ||
                    "hk" in subtags ||
                    "mo" in subtags ||
                    "yue" in subtags
                if (traditional) "zh" else null
            }
            "pt" -> if (tag != "pt-br" && !tag.startsWith("pt-br-")) "pt" else null
            else -> null
        }
    }

    private fun matchSupportedLocale(rawTag: String): String? {
        val tag = rawTag.trim().replace('_', '-').lowercase()
        if (tag.isEmpty() || tag == "*") return null
        supportedByLowerTag[tag]?.let { return it }
        val language = tag.substringBefore('-')
        return when (language) {
            "zh" -> {
                val subtags = tag.split('-')
                val traditional = "hant" in subtags ||
                    "tw" in subtags ||
                    "hk" in subtags ||
                    "mo" in subtags ||
                    "yue" in subtags
                if (traditional) null else "zh-CN"
            }
            "pt" -> if (tag == "pt" || tag == "pt-br" || tag.startsWith("pt-br-")) "pt-BR" else null
            else -> supportedByLowerTag[language]
        }
    }

    fun contentFor(acceptLanguage: String?): StarterTemplateContent =
        contentByLocale[negotiateLocale(acceptLanguage)] ?: contentByLocale.getValue(DEFAULT_LOCALE)

    fun laneSpecs(template: BoardTemplate, acceptLanguage: String?): List<TemplateLaneSpec> {
        val base = BoardTemplateLanes.forTemplate(template)
        val content = contentFor(acceptLanguage)
        val names = when (template) {
            BoardTemplate.ClassicKanban -> content.classicLanes
            BoardTemplate.WeeklyPlanner -> content.weeklyPlannerLanes
            BoardTemplate.DailyRoutines -> content.dailyRoutinesLanes
            BoardTemplate.StudyLearning -> content.studyLearningLanes
            BoardTemplate.RetroStartStopContinue -> content.retroLanes
            BoardTemplate.Blank -> emptyList()
        }
        return base.mapIndexed { index, spec ->
            spec.copy(name = names.getOrElse(index) { spec.name })
        }
    }

    fun samples(template: BoardTemplate, acceptLanguage: String?): List<StarterSample> {
        val content = contentFor(acceptLanguage)
        return when (template) {
            BoardTemplate.ClassicKanban -> content.classicSamples
            BoardTemplate.WeeklyPlanner -> content.weeklyPlannerSamples
            BoardTemplate.DailyRoutines -> content.dailyRoutinesSamples
            BoardTemplate.StudyLearning -> content.studyLearningSamples
            BoardTemplate.RetroStartStopContinue -> content.retroSamples
            BoardTemplate.Blank -> emptyList()
        }
    }
}
