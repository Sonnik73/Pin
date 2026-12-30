package com.sonnik.pin.desktop

import com.sonnik.pin.engine.HelpTopic
import com.sonnik.pin.ui.primaryInk
import com.sonnik.pin.ui.tertiaryInk
import com.sonnik.pin.ui.PinButton
import com.sonnik.pin.ui.PinFilterChip
import com.sonnik.pin.ui.PinOutlinedButton
import com.sonnik.pin.ui.PinTextButton
import com.sonnik.pin.data.ContactDraft
import com.sonnik.pin.data.contactSearchFields
import com.sonnik.pin.ui.ContactFields
import com.sonnik.pin.ui.PersonPhoneLine
import com.sonnik.pin.ui.PersonOverview
import com.sonnik.pin.ui.PersonDetail
import com.sonnik.pin.ui.rememberContacts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.data.RecordEdits
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.GiftStatus
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Occasions
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.tr
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------- Люди ----------

/** Человек для списка: ближайший день рождения, сколько до него и сколько подарков-идей и купленных. */
internal data class PersonRow(
    val person: PersonEntity,
    val birthday: RecordEdits.Birthday?,
    val nextDay: Long?,
    val ideas: Int,
    val bought: Int,
)

internal fun personRows(data: PinData, today: Long): List<PersonRow> {
    // Подарки — одним проходом по записям: строке нужны два числа.
    val ideas = HashMap<String, Int>()
    val bought = HashMap<String, Int>()
    for (g in data.entries) {
        if (g.deleted || g.entryType != EntryType.GIFT) continue
        val pid = g.personId ?: continue
        when (GiftStatus.parse(g.giftStatus)) {
            GiftStatus.IDEA -> ideas[pid] = (ideas[pid] ?: 0) + 1
            GiftStatus.BOUGHT -> bought[pid] = (bought[pid] ?: 0) + 1
            GiftStatus.GIVEN -> Unit
        }
    }
    return data.people.filter { !it.deleted }.map { p ->
        val b = Edits.birthdayOf(data, p.id)
        val next = b?.let { runCatching { RepeatRule.Yearly(it.month, it.day).nextAfter(today - 1, today) }.getOrNull() }
        PersonRow(p, b, next, ideas[p.id] ?: 0, bought[p.id] ?: 0)
    }.sortedWith(compareBy<PersonRow> { it.nextDay ?: Long.MAX_VALUE }.thenBy { it.person.name })
}

/** [openId] — человека, чью карточку открыли с другого экрана (метка «👤» в задаче); после открытия его сбрасывают. */
@Composable
internal fun PeoplePane(
    data: PinData,
    today: Long,
    store: PinStore?,
    openId: String? = null,
    onOpened: () -> Unit = {},
    /** Открыть задачи человека — отдельным окном над карточкой (id человека). */
    onOpenTasks: (String) -> Unit = {},
    /** Задачи людей, посчитанные одним проходом на смену данных; без параметра вкладка считает их сама. */
    index: Assignments.Index = remember(data, today) { Assignments.index(data.people, data.entries, today) },
) {
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf<com.sonnik.pin.engine.BirthdayText.Result?>(null) }
    var sharing by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val actions = LocalActions.current
    val rows = remember(data, today) { personRows(data, today) }
    // Сколько открытых задач у каждого — из индекса, что построен один раз на смену данных.
    val taskCounts = remember(index) { index.counts() }
    LaunchedEffect(openId) {
        if (openId != null) {
            // Под редактором, открытым из карточки, метка другого человека не заменяет эту карточку (в ней могло быть
            // недописанное): его список открывается окном поверх.
            if (editing != null && editing != openId) onOpenTasks(openId) else if (rows.any { it.person.id == openId }) editing = openId
            onOpened()
        }
    }
    val shown = remember(rows, query) {
        val byId = rows.associate { it.person.id to it.person }
        if (query.isBlank()) rows else rows.filter { com.sonnik.pin.engine.Search.matchesAll(query, it.person.contactSearchFields(byId)) }
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 20.dp)) {
            PaneHeader(tr("Люди"), tr("Дни рождения — ближайшие сверху"), tr("Человек")) { creating = true }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
                val scope = rememberCoroutineScope()
                // Файл читается и разбирается в фоне: раньше выбранный файл целиком читался в обработчике щелчка, и большое
                // окно висело на время чтения. Размер проверяется до чтения ([readPeopleFile]).
                var reading by remember { mutableStateOf(false) }
                PinOutlinedButton(
                    enabled = !reading,
                    onClick = {
                        val file = pickFile(tr("Добавить людей из файла (.zip, .vcf, .txt)")) ?: return@PinOutlinedButton
                        reading = true
                        scope.launch {
                            val read = withContext(Dispatchers.IO) { readPeopleFile(file, LocalDate.ofEpochDay(today).year) }
                            reading = false
                            when (read) {
                                is PeopleFileRead.Read -> if (read.result.people.isEmpty()) {
                                    notice = NO_PEOPLE_IN_FILE
                                } else {
                                    notice = null
                                    importing = read.result
                                }
                                PeopleFileRead.TooBig -> notice = tr("Файл больше {0} МБ — в нём точно не только люди. Подойдёт .zip или .vcf из «Поделиться людьми».", MAX_PEOPLE_FILE_MB)
                                PeopleFileRead.Failed -> notice = tr("Не удалось прочитать файл «{0}». Подойдёт .zip или .vcf из «Поделиться людьми», .vcf из контактов или .txt с именем и датой в строке.", file.name)
                            }
                        }
                    },
                ) { Text(if (reading) tr("Читаю файл…") else tr("Импорт из файла…")) }
                if (rows.isNotEmpty()) PinOutlinedButton(onClick = { sharing = true }) { Text(tr("Поделиться…")) }
            }
            notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiaryInk, modifier = Modifier.padding(bottom = 8.dp)) }
            OutlinedTextField(query, { query = it }, placeholder = { Text(tr("Имя, телефон, супруг, заметка")) }, textStyle = fieldTextStyle, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
        }
        LazyColumn(Modifier.widthIn(max = 820.dp).fillMaxWidth().weight(1f).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (shown.isEmpty()) item { Hint(if (rows.isEmpty()) tr("Пока никого нет. Добавьте человека и его день рождения.") else tr("Никого не нашлось")) }
            items(shown, key = { it.person.id }) { row ->
                Card(onClick = { editing = row.person.id }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(initialOf(row.person.name), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(row.person.name, style = MaterialTheme.typography.bodyLarge)
                            PersonPhoneLine(row.person.phone)
                            val parts = buildList {
                                add(Relation.title(row.person.relation))
                                row.birthday?.let { b -> add("🎂 " + Occasions.nextBirthdayText(b.month, b.day, b.year, today)) }
                                if (row.ideas > 0) add(tr("🎁 идей: {0}", row.ideas))
                                if (row.bought > 0) add(tr("куплено: {0}", row.bought))
                                taskCounts[row.person.id]?.let { add(tr("👤 задач: {0}", it)) }
                            }
                            Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (row.person.note.isNotBlank()) {
                                Text(row.person.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        row.nextDay?.let { d ->
                            val left = d - today
                            if (left <= 7) {
                                Text(
                                    if (left == 0L) tr("сегодня") else tr("через {0}", "$left ${RuText.plural(left, "день", "дня", "дней")}"),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primaryInk,
                                )
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
    val incoming = importing
    if (store != null && incoming != null) {
        EditDialog(tr("Импорт людей"), 680, topic = HelpTopic.SHARE, onClose = { importing = null }) {
            ImportPeopleContent(data, incoming, onImport = { chosen ->
                store.commit { Edits.importPeople(it, chosen, today, System.currentTimeMillis()).first }
                val n = com.sonnik.pin.engine.PeopleImport.plan(Edits.peopleBirthdays(data), chosen).count { it.second != com.sonnik.pin.engine.ImportAction.SKIP }
                notice = tr("Добавлено или дополнено: {0}", n) + (incoming.skipped.takeIf { it.isNotEmpty() }?.let { tr(" · строки без даты пропущены: {0}", it.joinToString(", ")) } ?: "")
                importing = null
            }, onClose = { importing = null })
        }
    }
    if (sharing) {
        EditDialog(tr("Поделиться людьми"), 680, topic = HelpTopic.SHARE, onClose = { sharing = false }) {
            SharePeopleContent(data, onSave = { ids ->
                val people = Edits.sharedPeople(data, ids)
                val target = saveFile(tr("Сохранить людей"), com.sonnik.pin.engine.PeopleFile.fileName(people))
                if (target != null) {
                    runCatching { target.writeBytes(com.sonnik.pin.engine.PeopleFile.zip(people)) }
                        .onSuccess { notice = tr("Сохранено: {0}. Этот .zip можно переслать в Telegram — на телефоне откройте его в Pin.", target.path) }
                        .onFailure { notice = tr("Не удалось сохранить: {0}", it.message) }
                    sharing = false
                }
            }, onClose = { sharing = false })
        }
    }
    if (store != null && (creating || editing != null)) {
        val id = editing
        val requestClose = remember(id) { mutableStateOf<(() -> Unit)?>(null) }
        // 720, а не 640: строка «Задачи» помещается без прокрутки.
        EditDialog(if (id == null) tr("Новый человек") else tr("Человек"), 720, topic = HelpTopic.PERSON, onClose = { requestClose.value?.invoke() }) {
            PersonContent(
                data, id, today,
                registerClose = { requestClose.value = it },
                onSave = { name, relation, note, birthday, remind, contacts ->
                    // Записи уже нет (удалили на другом устройстве) — окно не закрывают: набранное ещё можно забрать.
                    if (store.commitPerson(id) { Edits.savePerson(it, id, name, relation, note, birthday, remind, today, System.currentTimeMillis(), contacts).first }) {
                        creating = false
                        editing = null
                    }
                },
                onDelete = { pid -> store.commit { Edits.deletePerson(it, pid, System.currentTimeMillis()) }; editing = null },
                onClose = { creating = false; editing = null },
                onSaveGift = { gid, gift -> store.commitEditOrNotice(gid) { Edits.saveGift(it, gid, gift, System.currentTimeMillis()).first } },
                onGiftStatus = { gid, status -> store.commitEdit(gid) { Edits.setGiftStatus(it, gid, status, System.currentTimeMillis()) } },
                onDeleteGift = { gid -> store.commit { Edits.delete(it, gid, System.currentTimeMillis()) } },
                onOpenTasks = { id?.let(onOpenTasks) },
                onPrintTasks = { id -> actions.printPerson(id) },
                index = index,
            )
        }
    }
}

/** Что сказано, когда в выбранном файле не нашлось людей. Геттер, а не const: текст зависит от языка, который меняется при работающей программе. */
internal val NO_PEOPLE_IN_FILE: String
    get() = tr("В файле не нашлось людей. Подойдёт .zip или .vcf из «Поделиться людьми», .vcf из контактов или .txt, где на каждой строке имя и дата: «Аня 10.11.1997».")

/** Файл людей больше этого не читается: людям столько не нужно, а память и время — общие. */
internal const val MAX_PEOPLE_FILE_BYTES = 64L * 1024 * 1024
internal const val MAX_PEOPLE_FILE_MB = 64

/** Прочитанный файл людей: [Read] — люди и пропущенные строки; иначе — почему не получилось. */
internal sealed interface PeopleFileRead {
    data class Read(val result: com.sonnik.pin.engine.BirthdayText.Result) : PeopleFileRead
    data object TooBig : PeopleFileRead
    data object Failed : PeopleFileRead
}

/**
 * Прочитать файл людей (.zip с .vcf/.txt, .vcf, .txt): размер проверяется до чтения, ошибка чтения и разбора — [PeopleFileRead.Failed],
 * а не падение. Читает диск и разбирает весь файл — вызывать не в главном потоке интерфейса.
 */
internal fun readPeopleFile(file: java.io.File, year: Int, maxBytes: Long = MAX_PEOPLE_FILE_BYTES): PeopleFileRead {
    if (file.length() > maxBytes) return PeopleFileRead.TooBig
    val parsed = runCatching { com.sonnik.pin.engine.PeopleFile.parse(file.readBytes(), year) }.getOrNull() ?: return PeopleFileRead.Failed
    return PeopleFileRead.Read(parsed)
}

/** Первая буква имени — целым знаком: эмодзи и редкие буквы занимают две ячейки UTF-16, и половина давала битый значок в кружке. */
internal fun initialOf(name: String): String {
    if (name.isEmpty()) return ""
    return String(Character.toChars(name.codePointAt(0))).uppercase()
}

/** «29.11.1975» или «29.11» → день рождения; год — четыре цифры из диапазона [RuText.MIN_YEAR]..[RuText.MAX_YEAR]. */
internal fun parseBirthday(text: String): RecordEdits.Birthday? {
    val m = Regex("""^\s*(\d{1,2})[./-](\d{1,2})(?:[./-](\d{4}))?\s*$""").matchEntire(text) ?: return null
    val d = m.groupValues[1].toInt()
    val mo = m.groupValues[2].toInt()
    val y = m.groupValues[3].toIntOrNull()
    if (y != null && !RuText.yearAllowed(y)) return null
    // 29 февраля проверяем на високосном годе.
    val ok = runCatching { LocalDate.of(y ?: 2024, mo, d) }.isSuccess
    return if (ok) RecordEdits.Birthday(mo, d, y) else null
}

/** Дни напоминания из поля («7, 1»): null — всё разобралось (пусто — не напоминать), иначе текст ошибки. Раньше «за неделю»
 *  и «100» отбрасывались молча — напоминаний не было вовсе, а поле выглядело принятым. */
internal fun remindDaysProblem(text: String): String? = Occasions.remindDaysProblem(text)

/** «Человек» карточка: проверка полей — null — всё верно, иначе текст ошибки. */
internal fun personProblem(
    name: String,
    dateText: String,
    birthday: RecordEdits.Birthday?,
    remindText: String,
    /** Нынешний год — день рождения в будущем не принимается. */
    year: Int,
): String? = when {
    Markdown.nameProblem(name) != null -> Markdown.nameProblem(name)
    dateText.isNotBlank() && birthday == null -> tr("День рождения — в виде 29.11.1975 или 29.11")
    birthday?.year?.let { it > year } == true -> tr("Год рождения позже нынешнего — проверьте дату")
    birthday == null -> null
    else -> remindDaysProblem(remindText)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PersonContent(
    data: PinData,
    id: String?,
    today: Long,
    onSave: (String, String, String, RecordEdits.Birthday?, List<Int>, ContactDraft) -> Unit,
    onDelete: (String) -> Unit,
    onClose: () -> Unit,
    registerClose: ((() -> Unit) -> Unit)? = null,
    onSaveGift: (String?, RecordEdits.GiftDraft) -> Boolean = { _, _ -> false },
    onGiftStatus: (String, GiftStatus) -> Unit = { _, _ -> },
    onDeleteGift: (String) -> Unit = {},
    /** Открыть задачи этого человека — окном над карточкой, строками «Сегодня». */
    onOpenTasks: () -> Unit = {},
    /** Распечатать открытые задачи этого человека (id человека) — лист, который вручают на бумаге. */
    onPrintTasks: (String) -> Unit = {},
    /** Задачи людей, посчитанные одним проходом на смену данных; без параметра карточка считает их сама. */
    index: Assignments.Index = remember(data, today) { Assignments.index(data.people, data.entries, today) },
) {
    val person = id?.let { pid -> data.people.firstOrNull { it.id == pid && !it.deleted } }
    var editingPerson by remember(id) { mutableStateOf(id == null) }
    // Правка подарка: null — закрыта, "" — новая идея.
    var giftEditing by remember(id) { mutableStateOf<String?>(null) }
    val birthday = remember(id, data) { id?.let { Edits.birthdayOf(data, it) } }
    val remindOld = remember(id, data) {
        data.entries.firstOrNull { !it.deleted && it.entryType == EntryType.BIRTHDAY && it.personId == id }?.remindDays
    }
    var name by remember(id) { mutableStateOf(person?.name ?: "") }
    var relation by remember(id) { mutableStateOf(person?.relation ?: Relation.FRIEND.name) }
    var note by remember(id) { mutableStateOf(person?.note ?: "") }
    var contacts by rememberContacts(person, data.people)
    val spouse = contacts.match(data.people, id, name)
    val initialDate = birthday?.let { b -> "${b.day}.%02d".format(b.month) + (b.year?.let { ".$it" } ?: "") } ?: ""
    val initialRemind = Occasions.parseRemindDays(remindOld ?: "7,1").joinToString(", ")
    var date by remember(id) { mutableStateOf(initialDate) }
    var remind by remember(id) { mutableStateOf(initialRemind) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    val parsed = if (date.isBlank()) null else parseBirthday(date)
    val remindDays = Occasions.parseRemindDays(remind)
    val year = LocalDate.ofEpochDay(today).year
    val nameProblem = Markdown.nameProblem(name)
    // «Сохранить» недоступен, пока ничего не менялось: пустое сохранение переписывало человека, его день рождения и весь файл.
    // Дни напоминания сверяются, только когда день рождения есть: без него они никуда не записываются.
    val unchanged = person != null && person.name == name.trim() && person.relation == Relation.key(relation) && person.note == note &&
        birthday == parsed && (parsed == null || (remindDaysProblem(remind) == null && Occasions.parseRemindDays(remindOld) == remindDays)) &&
        contacts == ContactDraft.of(person, data.people)
    // Удаление человека — в два шага: уходят его день рождения и все подарки, отмены в Windows-версии нет.
    val askDelete = rememberAsk(id) { person?.let { onDelete(it.id) } }
    // «Выход» спрашивает о набранном: окно отмечает себя, пока «Сохранить» есть чем нажать.
    val draftKey = remember { Any() }
    DisposableEffect(draftKey) { onDispose { Drafts.forget(draftKey) } }
    var askDiscard by remember(id) { mutableStateOf(false) }
    val dirty = name != person?.name.orEmpty() || note != person?.note.orEmpty() ||
        relation != (person?.relation ?: Relation.FRIEND.name) || date != initialDate ||
        remind != initialRemind || contacts != ContactDraft.of(person, data.people)
    fun discard() {
        askDiscard = false
        if (person == null) return onClose()
        name = person.name
        note = person.note
        relation = person.relation
        date = initialDate
        remind = initialRemind
        contacts = ContactDraft.of(person, data.people)
        error = null
        editingPerson = false
    }
    fun back() {
        if (!editingPerson) onClose() else if (dirty) askDiscard = true else discard()
    }
    if (askDiscard) com.sonnik.pin.ui.DiscardPersonChanges(::discard) { askDiscard = false }
    SideEffect {
        registerClose?.invoke(::back)
        if (editingPerson && dirty) Drafts.set(draftKey) else Drafts.forget(draftKey)
    }

    DialogBody(
        buttons = {
            if (!editingPerson) {
                Spacer(Modifier.weight(1f))
                PinOutlinedButton(onClick = onClose) { Text(tr("Закрыть")) }
                PinButton(onClick = { editingPerson = true }) { Text(tr("Редактировать")) }
                return@DialogBody
            }
            if (person != null) TwoStepButton(askDelete, tr("Удалить"), tr("Удалить человека?"))
            Spacer(Modifier.weight(1f))
            PinOutlinedButton(onClick = ::back) { Text(tr("Отмена")) }
            // Ошибка проверки показывается по нажатию — строкой над кнопками, всегда на виду (раньше она была в конце полей,
            // за нижней кромкой окна).
            PinButton(enabled = !unchanged && spouse.problem == null, onClick = {
                val problem = personProblem(name, date, parsed, remind, year)
                if (problem != null) error = problem else onSave(name, relation, note, parsed, remindDays, contacts)
            }) { Text(tr("Сохранить")) }
        },
        error = error,
    ) {
        if (!editingPerson && person != null) {
            PersonOverview(person, ContactDraft.of(person, data.people), birthday, initialRemind, today)
        } else {
            OutlinedTextField(
                name, { name = it; error = null },
                label = { Text(tr("Имя")) }, textStyle = fieldTextStyle, singleLine = true,
                // Имя со знаками «[ ] |» — ошибка сразу: из него не собрать упоминание «[[Имя]]», и поручения молча не работали.
                // Пустое — после неудачного «Сохранить».
                isError = nameProblem != null && (error != null || name.isNotBlank()),
                modifier = Modifier.fillMaxWidth(),
            )
            FieldLabel(tr("Кто это"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                (Relation.entries.map { it.name to it.title } + Relation.customOf(data.people.map { it.relation }).map { it to it }).forEach { (key, title) ->
                    PinFilterChip(selected = Relation.key(relation) == Relation.key(key), onClick = { relation = key }, label = { Text(title) })
                }
            }
            OutlinedTextField(
                if (Relation.known(relation) == null) relation else "",
                { relation = it },
                label = { Text(tr("Или своя категория")) },
                textStyle = fieldTextStyle,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                date, { date = it; error = null },
                label = { Text(tr("День рождения")) },
                textStyle = fieldTextStyle,
                singleLine = true,
                isError = date.isNotBlank() && (parsed == null || parsed.year?.let { it > year } == true),
                supportingText = {
                    Text(parsed?.let { Occasions.nextBirthdayText(it.month, it.day, it.year, today) } ?: tr("29.11.1975, год можно не писать"))
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (parsed != null) OutlinedTextField(
                remind, { remind = it; error = null },
                label = { Text(tr("Напомнить за, дней")) },
                textStyle = fieldTextStyle,
                singleLine = true,
                // «за неделю» и «100» раньше отбрасывались молча — напоминаний не было вовсе.
                isError = remindDaysProblem(remind) != null,
                supportingText = { Text(tr("числа от 1 до 60 через запятую, например 7, 1; пусто — не напоминать")) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        // Задачи — над заметкой: вход в список виден, как только открылась карточка, каким бы длинным ни был текст заметки.
        if (person != null) {
            // Счётчик сходится со списком: его считает то же правило, что раскладывает задачи по разделам.
            val tasks = remember(index, person.id) { index.sections(person).size }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                PinTextButton(onClick = onOpenTasks) { Text(tr("Задачи · {0} →", tasks)) }
                Spacer(Modifier.weight(1f))
                if (tasks > 0 && com.sonnik.pin.engine.Feature.PRINT.on()) PinTextButton(onClick = { onPrintTasks(person.id) }) { Text(tr("Печать задач…")) }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        person?.let { com.sonnik.pin.ui.DocumentLinks("people/" + it.id) }
        if (editingPerson) {
            OutlinedTextField(note, { note = it }, label = { Text(tr("Заметка: что любит, размеры…")) }, minLines = 3, modifier = Modifier.fillMaxWidth())
            ContactFields(data.people, id, contacts, spouse, textStyle = fieldTextStyle) { contacts = it }
        } else PersonDetail(tr("Заметка"), note)
        val gifts = remember(data, person) { person?.let { data.giftsOf(it.id) }.orEmpty() }
        if (person != null && (editingPerson || gifts.isNotEmpty())) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                FieldLabel(tr("Подарки"))
                Spacer(Modifier.weight(1f))
                if (editingPerson) PinTextButton(onClick = { giftEditing = "" }) { Text(tr("+ Идея")) }
            }
            if (editingPerson && gifts.isEmpty()) Hint(tr("Идеи подарков: что подарить, цена, ссылка. Щелчок по статусу: идея → куплен → подарен."))
            gifts.forEach { g ->
                val status = GiftStatus.parse(g.giftStatus)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).then(if (editingPerson) Modifier.clickable { giftEditing = g.id } else Modifier).padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(g.title, textDecoration = if (status == GiftStatus.GIVEN) androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
                        val meta = listOfNotNull(g.price, occasionTitle(data, g.occasionId)?.let { tr("к: {0}", it) }, g.link)
                        if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (!editingPerson || status == GiftStatus.GIVEN) Text(status.title) else PinFilterChip(
                        selected = status != GiftStatus.IDEA,
                        onClick = { status.next()?.let { onGiftStatus(g.id, it) } },
                        label = { Text(status.title) },
                    )
                }
            }
        }
    }
    val giftId = giftEditing
    if (person != null && giftId != null) {
        EditDialog(if (giftId.isEmpty()) tr("Идея подарка") else tr("Подарок"), 560, topic = HelpTopic.GIFTS, onClose = { giftEditing = null }) {
            GiftContent(
                data, person, giftId.ifEmpty { null },
                onSave = { gift -> if (onSaveGift(giftId.ifEmpty { null }, gift)) giftEditing = null },
                onDelete = { onDeleteGift(giftId); giftEditing = null },
                onClose = { giftEditing = null },
            )
        }
    }
}

internal fun PinData.giftsOf(personId: String): List<EntryEntity> =
    entries.filter { !it.deleted && it.entryType == EntryType.GIFT && it.personId == personId }.sortedBy { GiftStatus.parse(it.giftStatus).ordinal }

internal fun occasionTitle(data: PinData, occasionId: String?): String? {
    val e = occasionId?.let(data.byId::get) ?: return null
    return if (e.entryType == EntryType.BIRTHDAY) tr("день рождения") else e.title
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GiftContent(data: PinData, person: PersonEntity, id: String?, onSave: (RecordEdits.GiftDraft) -> Unit, onDelete: () -> Unit, onClose: () -> Unit) {
    val gift = id?.let(data.byId::get)
    val birthday = data.entries.firstOrNull { !it.deleted && it.entryType == EntryType.BIRTHDAY && it.personId == person.id }
    var title by remember(id) { mutableStateOf(gift?.title ?: "") }
    var price by remember(id) { mutableStateOf(gift?.price ?: "") }
    var link by remember(id) { mutableStateOf(gift?.link ?: "") }
    var status by remember(id) { mutableStateOf(GiftStatus.parse(gift?.giftStatus)) }
    var occasion by remember(id) { mutableStateOf(gift?.occasionId ?: birthday?.id) }
    // «Сохранить» недоступен, пока ничего не менялось: пустое сохранение переписывало запись и весь файл.
    val unchanged = gift != null && gift.title == title.trim() && gift.price == price.trim().ifEmpty { null } && gift.link == link.trim().ifEmpty { null } &&
        gift.occasionId == occasion && status == GiftStatus.parse(gift.giftStatus)
    val askDelete = rememberAsk(id) { onDelete() }
    // «Выход» спрашивает о набранном: окно отмечает себя, пока «Сохранить» есть чем нажать.
    val draftKey = remember { Any() }
    DisposableEffect(draftKey) { onDispose { Drafts.forget(draftKey) } }
    SideEffect { if (title.isNotBlank() && !unchanged) Drafts.set(draftKey) else Drafts.forget(draftKey) }
    val occasions = buildList {
        birthday?.let { add(it.id to tr("День рождения")) }
        data.entries.filter { it.entryType == EntryType.HOLIDAY && !it.disabled && !it.deleted }.sortedBy { it.dueDay }.forEach { add(it.id to it.title) }
    }
    DialogBody(
        buttons = {
            if (gift != null) TwoStepButton(askDelete, tr("Удалить"), tr("Удалить подарок?"))
            Spacer(Modifier.weight(1f))
            PinOutlinedButton(onClick = onClose) { Text(tr("Отмена")) }
            PinButton(
                enabled = title.isNotBlank() && !unchanged,
                onClick = { onSave(RecordEdits.GiftDraft(title, person.id, occasion, price, link, status, gift?.body ?: "")) },
            ) { Text(tr("Сохранить")) }
        },
    ) {
        Hint(tr("Для: {0}", person.name))
        OutlinedTextField(title, { title = it }, label = { Text(tr("Что подарить")) }, textStyle = fieldTextStyle, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(price, { price = it }, label = { Text(tr("Цена")) }, textStyle = fieldTextStyle, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(link, { link = it }, label = { Text(tr("Ссылка")) }, textStyle = fieldTextStyle, singleLine = true, modifier = Modifier.fillMaxWidth())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GiftStatus.entries.forEach { choice ->
                PinFilterChip(selected = status == choice, onClick = { status = choice }, label = { Text(choice.title) })
            }
        }
        FieldLabel(tr("Повод"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PinFilterChip(selected = occasion == null, onClick = { occasion = null }, label = { Text(tr("Без повода")) })
            occasions.forEach { (oid, label) -> PinFilterChip(selected = occasion == oid, onClick = { occasion = oid }, label = { Text(label) }) }
        }
    }
}
