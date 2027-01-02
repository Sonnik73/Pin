package com.sonnik.pin.ui

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.BoxWithConstraints
import com.sonnik.pin.engine.HelpTopic
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.MoreVert
import com.sonnik.pin.engine.Search
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.ContactDraft
import com.sonnik.pin.data.contactSearchFields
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
import java.time.LocalDate
import com.sonnik.pin.engine.tr

/** День рождения человека из записей. */
internal fun PinUi.birthdayOf(personId: String): EntryEntity? =
    entries.values.firstOrNull { it.entryType == EntryType.BIRTHDAY && it.personId == personId }

/**
 * Всё, что вкладка «Люди», карточка и список задач читают из записей, — одним проходом на смену данных: дни рождения,
 * подарки и задачи людей ([Assignments.Index]). Без него каждая строка списка перечитывала бы все записи при каждой
 * перерисовке.
 */
class PeopleIndex(ui: PinUi) {
    /** Записи каждого человека в порядке записей. */
    private val own: Map<String, List<EntryEntity>> = ui.entries.values.filter { it.personId != null }.groupBy { it.personId!! }

    val assignments: Assignments.Index = Assignments.index(ui.people, ui.entries.values, ui.today)

    fun birthdayOf(personId: String): EntryEntity? = own[personId]?.firstOrNull { it.entryType == EntryType.BIRTHDAY }

    /** Подарки человека по статусу: идея, куплен, подарен. */
    fun giftsOf(personId: String): List<EntryEntity> =
        (own[personId] ?: emptyList()).filter { it.entryType == EntryType.GIFT }.sortedBy { GiftStatus.parse(it.giftStatus).ordinal }
}

/** «5 марта, через 124 дня» — ближайший день рождения; возраст к нему — отдельно ([birthdayAge]). */
private fun birthdayLine(birthday: EntryEntity, today: Long): String {
    val rule = birthday.rule as? RepeatRule.Yearly ?: return ""
    val day = birthday.dueDay ?: return RuText.dayMonth(rule.day, rule.month)
    val left = day - today
    val whenText = when (left) {
        0L -> tr("сегодня!")
        1L -> tr("завтра")
        else -> tr("через {0} {1}", left, RuText.plural(left, "день", "дня", "дней"))
    }
    // Запятая между датой и словами — одна и та же в обоих языках; сами слова переведены выше.
    return "${RuText.dayMonth(rule.day, rule.month)}, $whenText"
}

/** «исполнится 31» — возраст на ближайший день рождения; null — год рождения не записан или день не назначен. */
private fun birthdayAge(birthday: EntryEntity): String? {
    val rule = birthday.rule as? RepeatRule.Yearly ?: return null
    val day = birthday.dueDay ?: return null
    return Occasions.ageOn(birthday.birthYear, day)?.let { tr("исполнится {0}", it) }
}

/**
 * Чем поле даты с годом (день рождения) заполнено неверно; null — ошибки нет. Ошибку показывает только дописанная дата:
 * без года это 4 цифры, с годом — 8; 5–7 цифр — год на половине ввода, и красным поле не становится. Будущий год —
 * ошибка (возраст такого человека нигде не показался бы, а подсказка молчала); диапазон лет — общий для всех полей даты ([RuText]).
 */
internal fun dateProblem(digits: String, today: Long): String? {
    if (digits.length != 4 && digits.length != 8) return null
    // День и месяц проверяем без года: общее правило даты отвергает и год вне диапазона, а о годе нужно сказать отдельно.
    val dayMonth = RuText.parseDayMonth(RuText.dateFromDigits(digits.take(4))) ?: return tr("Не похоже на дату")
    if (digits.length == 4) return null
    val year = digits.substring(4).toIntOrNull() ?: return tr("Не похоже на дату")
    return when {
        // 29 февраля в обычном году.
        !runCatching { LocalDate.of(year, dayMonth.month, dayMonth.day) }.isSuccess -> tr("Не похоже на дату")
        year > LocalDate.ofEpochDay(today).year -> tr("Год рождения в будущем")
        !RuText.yearAllowed(year) -> tr("Год — от {0} до {1}", RuText.MIN_YEAR, RuText.MAX_YEAR)
        else -> null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeopleScreen(
    ui: PinUi,
    onOpen: (String) -> Unit,
    onAdd: () -> Unit,
    onSettings: () -> Unit,
    onShare: (List<String>) -> Unit = {},
    onImportFile: (android.net.Uri) -> Unit = {},
) {
    var menu by rememberSaveable { mutableStateOf(false) }
    var sharing by rememberSaveable { mutableStateOf(false) }
    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(onImportFile) }
    var query by rememberSaveable { mutableStateOf("") }
    // Записи читаются один раз на смену данных; дальше список и его строки только раскладывают готовое.
    val index = remember(ui) { PeopleIndex(ui) }
    // Ближайшие дни рождения сверху.
    val all = remember(ui.people, index) { ui.people.sortedBy { index.birthdayOf(it.id)?.dueDay ?: Long.MAX_VALUE } }
    val taskCounts = remember(index) { index.assignments.counts() }
    // Ищем по контактам, категории, заметке и подаркам.
    val people = remember(all, index, query) {
        val byId = all.associateBy { it.id }
        if (query.isBlank()) all else all.filter { p -> Search.matchesAll(query, p.contactSearchFields(byId) + index.giftsOf(p.id).map { it.title }) }
    }
    if (sharing) {
        SharePeopleDialog(ui.shareRows(), onShare = { ids -> sharing = false; onShare(ids) }, onDismiss = { sharing = false })
    }
    Scaffold(
        modifier = Modifier.wallpaper(),
        containerColor = tabCanvasColor(),
        topBar = {
            TopAppBar(
                title = {
                    BoxWithConstraints {
                        val full = tr("Люди и подарки")
                        if (maxWidth < 192.dp * LocalDensity.current.fontScale) {
                            Text(tr("Люди"), Modifier.semantics { contentDescription = full }, fontWeight = FontWeight.SemiBold)
                        } else Text(full, fontWeight = FontWeight.SemiBold)
                    }
                },
                actions = {
                    HelpButton(HelpTopic.PEOPLE)
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = tr("Ещё")) }
                    androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(tr("Поделиться людьми…")) },
                            leadingIcon = { Icon(Icons.Filled.Share, null) },
                            enabled = ui.people.isNotEmpty(),
                            onClick = { menu = false; sharing = true },
                        )
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(tr("Добавить из файла (.zip, .vcf, .txt)…")) },
                            leadingIcon = { Icon(Icons.Filled.Add, null) },
                            onClick = {
                                menu = false
                                runCatching { importLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "text/x-vcard", "text/vcard", "text/directory", "text/plain", "*/*")) }
                            },
                        )
                    }
                    IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, contentDescription = tr("Настройки")) }
                },
            )
        },
        floatingActionButton = {
            AddEntryButton(tr("Человек"), onClick = onAdd)
        },
    ) { padding ->
        if (all.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
                androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyIllustration(EmptyArt.PEOPLE, Modifier.padding(bottom = 16.dp))
                Text(
                    tr("Добавьте жену, друзей и родных — Pin напомнит о днях рождения и подскажет купить подарок заранее."),
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                }
            }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            item(key = "search") {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(tr("Имя, телефон, супруг, заметка"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, tr("Очистить")) }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            if (people.isEmpty()) {
                item(key = "nothing") {
                    Text(
                        tr("Никого не нашлось"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            }
            items(people, key = { it.id }) { person ->
                val birthday = index.birthdayOf(person.id)
                val gifts = index.giftsOf(person.id)
                PinCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), onClick = { onOpen(person.id) }) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(44.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            // Первый символ — целый: «🌟 Аня» начинается с эмодзи из двух Char, и take(1) оставлял от него сломанный знак.
                            Text(person.name.takeCodePoints(1).uppercase(), color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
                        }
                    }
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(person.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        PersonPhoneLine(person.phone)
                        // Под контактами выводим категорию и день рождения, затем возраст, подарки и задачи.
                        // Одной строкой «жена · 🎂 10 ноября, через 6 дней · исполнится 29 · 🎁 …» рвалась где придётся.
                        val first = listOfNotNull(Relation.title(person.relation), birthday?.let { "🎂 " + birthdayLine(it, ui.today) })
                        val ideas = gifts.count { GiftStatus.parse(it.giftStatus) == GiftStatus.IDEA }
                        val bought = gifts.count { GiftStatus.parse(it.giftStatus) == GiftStatus.BOUGHT }
                        val second = listOfNotNull(
                            birthday?.let { birthdayAge(it) },
                            if (ideas + bought > 0) tr("🎁 идей: {0}, куплено: {1}", ideas, bought) else null,
                            taskCounts[person.id]?.let { tr("👤 задач: {0}", it) },
                        )
                        Text(first.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (second.isNotEmpty()) {
                            Text(second.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                }
            }
        }
    }
}

/** Карточка человека: имя, кто это, день рождения, вход в его задачи и подарки. [personId] = null — новый человек. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PersonScreen(
    ui: PinUi,
    personId: String?,
    onSave: (name: String, relation: String, note: String, birthday: RecordEdits.Birthday?, remindDays: List<Int>, contacts: ContactDraft) -> Unit,
    onDelete: () -> Unit,
    onSaveGift: (String?, RecordEdits.GiftDraft, (Boolean) -> Unit) -> Unit,
    onGiftStatus: (String, GiftStatus) -> Unit,
    onDeleteEntry: (String) -> Unit,
    onClose: () -> Unit,
    /** Открыть задачи человека — экраном над карточкой, строками «Сегодня». */
    onOpenTasks: () -> Unit = {},
    /** Записи, прочитанные один раз на смену данных; без параметра карточка читает их сама. */
    index: PeopleIndex = remember(ui) { PeopleIndex(ui) },
    saving: Boolean = false,
) {
    val person: PersonEntity? = personId?.let { id -> ui.people.firstOrNull { it.id == id } }
    val birthday = person?.let { index.birthdayOf(it.id) }
    val initialDate = (birthday?.rule as? RepeatRule.Yearly)?.let { dateDigits(RuText.formatDayMonth(it.day, it.month, birthday?.birthYear)) } ?: ""
    var name by rememberSaveable { mutableStateOf(person?.name ?: "") }
    // Имя встроенной категории (WIFE, HUSBAND…) или своя категория текстом.
    var relation by rememberSaveable { mutableStateOf(person?.relation ?: Relation.FRIEND.name) }
    var customRelation by rememberSaveable { mutableStateOf(false) }
    var customText by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf(person?.note ?: "") }
    var contacts by rememberContacts(person, ui.people)
    val spouse = contacts.match(ui.people, personId, name)
    val context = androidx.compose.ui.platform.LocalContext.current
    var date by rememberSaveable { mutableStateOf(initialDate) }
    val initialRemind = Occasions.formatRemindDays(Occasions.parseRemindDays(birthday?.remindDays))
    var remind by rememberSaveable { mutableStateOf(initialRemind) }
    var giftEditor by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    // Просят сохранить человека под именем тёзки — ждём подтверждения.
    var confirmTwin by rememberSaveable { mutableStateOf(false) }

    val parsedDate = RuText.parseDayMonth(RuText.dateFromDigits(date))
    // Ошибка — только у дописанной даты (4 или 8 цифр); год на половине ввода — ещё не ошибка ([dateProblem]).
    val dateError = dateProblem(date, ui.today)
    // Имя, из которого не собрать «[[Имя]]» (со знаками [ ] |), не сохраняется молча — поле объясняет, что не так.
    val nameOk = Markdown.nameProblem(name) == null
    val nameProblem = Markdown.nameProblem(name)?.takeIf { name.isNotBlank() }
    // Своя степень родства должна быть названа: пустая строка сохранилась бы как «знакомый».
    val remindError = if (parsedDate == null) null else Occasions.remindDaysProblem(remind)
    val canSave = !saving && nameOk && remindError == null && dateError == null && (!customRelation || customText.isNotBlank()) && spouse.problem == null

    fun write() {
        onSave(
            name,
            Relation.key(if (customRelation) customText else relation),
            note,
            parsedDate?.let { RecordEdits.Birthday(it.month, it.day, it.year) },
            Occasions.parseRemindDays(remind),
            contacts,
        )
    }
    fun save() {
        if (!canSave) return
        // Тёзка: у двух людей с одним именем «[[Имя]]» в описаниях перестаёт обозначать кого-либо из них — не сохранять молча.
        val typed = name.trim()
        if (ui.people.any { !it.deleted && it.id != person?.id && Markdown.sameName(it.name, typed) }) confirmTwin = true else write()
    }

    var editingPerson by rememberSaveable(personId) { mutableStateOf(personId == null) }
    val dial: (String) -> Unit = { number ->
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.fromParts("tel", number, null)))
    }
    var askDiscard by rememberSaveable(personId) { mutableStateOf(false) }
    fun discard() {
        askDiscard = false
        if (person == null) return onClose()
        name = person.name
        note = person.note
        relation = person.relation
        contacts = ContactDraft.of(person, ui.people)
        customRelation = false
        customText = ""
        date = initialDate
        remind = initialRemind
        editingPerson = false
    }
    fun back() {
        if (!editingPerson) return onClose()
        val dirty = name != person?.name.orEmpty() || note != person?.note.orEmpty() ||
            relation != (person?.relation ?: Relation.FRIEND.name) || customRelation ||
            date != initialDate || remind != initialRemind || contacts != ContactDraft.of(person, ui.people)
        if (dirty) askDiscard = true else discard()
    }
    if (askDiscard) DiscardPersonChanges(::discard) { askDiscard = false }
    BackHandler(onBack = ::back)
    Scaffold(
        topBar = {
            if (!editingPerson) {
                DetailsBar(tr("Человек"), HelpTopic.PERSON, onClose) { editingPerson = true }
            } else EntryEditorBar(
                help = HelpTopic.PERSON,
                title = if (person == null) tr("Новый человек") else person.name,
                canSave = canSave,
                onClose = ::back,
                onSave = ::save,
                onDelete = if (person == null) null else ({ confirmDelete = true }),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(androidx.compose.runtime.key(editingPerson) { rememberScrollState() }).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!editingPerson && person != null) {
                PersonOverview(person, contacts, parsedDate?.let { RecordEdits.Birthday(it.month, it.day, it.year) }, remind, ui.today, dial)
            } else {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(tr("Имя")) },
                    singleLine = true,
                    // Имя со знаками [ ] | не подходит для «[[Имя]]» — поле говорит об этом сразу, а не молча принимает.
                    isError = nameProblem != null,
                    supportingText = nameProblem?.let { problem -> { Text(problem) } },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                )
                Text(tr("Кто это"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Relation.entries.forEach { r ->
                        PinFilterChip(
                            selected = !customRelation && Relation.known(relation) == r,
                            onClick = { relation = r.name; customRelation = false },
                            label = { Text(r.title) },
                        )
                    }
                    // Свои категории, уже заданные другим людям, и текущая своя у этого человека.
                    (Relation.customOf(ui.people.map { it.relation }) + listOfNotNull(relation.takeIf { Relation.known(it) == null }))
                        .distinct()
                        .forEach { c ->
                            PinFilterChip(
                                selected = !customRelation && relation == c,
                                onClick = { relation = c; customRelation = false },
                                label = { Text(c) },
                            )
                        }
                    PinFilterChip(
                        selected = customRelation,
                        onClick = { customRelation = true },
                        label = { Text(tr("+ Своя…")) },
                    )
                }
                if (customRelation) {
                    OutlinedTextField(
                        value = customText,
                        onValueChange = { customText = it },
                        label = { Text(tr("Своя категория")) },
                        placeholder = { Text(tr("крёстный, тренер, сосед")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                DateField(
                    digits = date,
                    onDigits = { date = it },
                    label = tr("День рождения"),
                    isError = dateError != null,
                    // Когда дата введена целиком — сразу видно ближайший день рождения и сколько исполнится.
                    supportingText = dateError ?: when {
                        parsedDate != null && date.length == 8 ->
                            "🎂 " + Occasions.nextBirthdayText(parsedDate.month, parsedDate.day, parsedDate.year, ui.today)
                        parsedDate != null && date.length == 4 ->
                            "🎂 " + Occasions.nextBirthdayText(parsedDate.month, parsedDate.day, null, ui.today) + tr(" · год можно не указывать")
                        else -> tr("ДД.ММ.ГГГГ — год, чтобы видеть возраст")
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (parsedDate != null) {
                    OutlinedTextField(
                        value = remind,
                        onValueChange = { remind = it },
                        isError = remindError != null,
                        label = { Text(tr("Напомнить за, дней")) },
                        supportingText = { Text(remindError ?: tr("Через запятую; в сам день появится задача «Поздравить»")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            // Задачи — над заметкой: вход в список виден, как только открылась карточка, каким бы длинным ни был текст заметки.
            if (person != null) {
                HorizontalDivider()
                // Счётчик сходится со списком: его считает то же правило, что раскладывает задачи по разделам.
                val tasks = remember(index, person.id) { index.assignments.sections(person).size }
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onOpenTasks).padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(tr("Задачи · {0}", tasks), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider()
            }
            person?.let { DocumentLinks("people/" + it.id) }
            if (editingPerson) {
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text(tr("Заметка")) }, minLines = 2, modifier = Modifier.fillMaxWidth(), keyboardOptions = SENTENCES)
                ContactFields(ui.people, personId, contacts, spouse, dial = dial) { contacts = it }
            } else PersonDetail(tr("Заметка"), note)
            val gifts = person?.let { index.giftsOf(it.id) }.orEmpty()
            if (person != null && (editingPerson || gifts.isNotEmpty())) {
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Подарки"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    if (editingPerson) PinTextButton(onClick = { giftEditor = "" }) { Text(tr("+ Идея")) }
                }
                if (editingPerson && gifts.isEmpty()) {
                    Text(tr("Идей пока нет."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                gifts.forEach { gift -> GiftRow(gift, ui, editingPerson, onClick = { giftEditor = gift.id }, onStatus = { onGiftStatus(gift.id, it) }) }
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    val editing = giftEditor
    if (editing != null && person != null) {
        var writing by remember(editing) { mutableStateOf(false) }
        GiftDialog(
            ui = ui,
            person = person,
            gift = if (editing.isEmpty()) null else ui.entries[editing],
            onSave = { gift ->
                if (!writing) {
                    writing = true
                    onSaveGift(editing.ifEmpty { null }, gift) { saved ->
                        writing = false
                        if (saved && giftEditor == editing) giftEditor = null
                    }
                }
            },
            onDelete = { onDeleteEntry(editing); giftEditor = null },
            onDismiss = { giftEditor = null },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(tr("Удалить «{0}»?", person?.name)) },
            text = { Text(tr("Вместе с днём рождения и подарками. Задачи останутся — только без этого человека.")) },
            confirmButton = { PinTextButton(onClick = { confirmDelete = false; onDelete(); onClose() }) { Text(tr("Удалить")) } },
            dismissButton = { PinTextButton(onClick = { confirmDelete = false }) { Text(tr("Отмена")) } },
        )
    }
    // Тёзка: с двумя людьми одного имени упоминание «[[Имя]]» в описаниях не находит ни того, ни другого — все такие
    // упоминания перестают быть ссылками. Сохранить можно, но не молча.
    if (confirmTwin) {
        val typed = name.trim()
        AlertDialog(
            onDismissRequest = { confirmTwin = false },
            title = { Text(tr("Уже есть человек с таким именем")) },
            text = { Text(tr("«{0}» теперь у двоих. Упоминание «[[{1}]]» в описаниях задач перестанет обозначать человека — поручения по имени не найдут ни одного из них.", typed, typed)) },
            confirmButton = { PinTextButton(onClick = { confirmTwin = false; write() }) { Text(tr("Всё равно сохранить")) } },
            dismissButton = { PinTextButton(onClick = { confirmTwin = false }) { Text(tr("Отмена")) } },
        )
    }
}

/** Название повода для подарка. */
private fun occasionTitle(ui: PinUi, occasionId: String?): String? {
    val e = occasionId?.let { ui.entries[it] } ?: return null
    return if (e.entryType == EntryType.BIRTHDAY) tr("день рождения") else e.title
}

@Composable
private fun GiftRow(gift: EntryEntity, ui: PinUi, editable: Boolean, onClick: () -> Unit, onStatus: (GiftStatus) -> Unit) {
    val status = GiftStatus.parse(gift.giftStatus)
    val uri = LocalUriHandler.current
    Row(Modifier.fillMaxWidth().then(if (editable) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(gift.title)
            val meta = listOfNotNull(gift.price, occasionTitle(ui, gift.occasionId)?.let { tr("к: {0}", it) })
            if (meta.isNotEmpty()) {
                Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            gift.link?.let { link ->
                Text(
                    link,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primaryInk,
                    maxLines = 1,
                    modifier = Modifier.clickable { runCatching { uri.openUri(link) } },
                )
            }
        }
        // Нажатие двигает статус дальше: идея → куплен → подарен — и не по кругу. Случайное нажатие на «подарен» возвращало
        // подарок в «идею», и напоминание «купить подарок» срабатывало заново. Вернуть статус можно в окне подарка.
        if (!editable) Text(status.title) else PinAssistChip(
            onClick = { status.next()?.let(onStatus) },
            label = { Text(status.title) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GiftDialog(
    ui: PinUi,
    person: PersonEntity,
    gift: EntryEntity?,
    onSave: (RecordEdits.GiftDraft) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var title by rememberSaveable { mutableStateOf(gift?.title ?: "") }
    var price by rememberSaveable { mutableStateOf(gift?.price ?: "") }
    var link by rememberSaveable { mutableStateOf(gift?.link ?: "") }
    // Статус — именем перечисления (сохраняемое состояние): здесь его можно и вернуть, чип в строке идёт только вперёд.
    var statusName by rememberSaveable { mutableStateOf(GiftStatus.parse(gift?.giftStatus).name) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val birthday = ui.birthdayOf(person.id)
    var occasion by rememberSaveable { mutableStateOf(gift?.occasionId ?: birthday?.id) }
    val occasions = buildList {
        birthday?.let { add(it.id to tr("День рождения")) }
        ui.entries.values.filter { it.entryType == EntryType.HOLIDAY && !it.disabled }
            .sortedBy { it.dueDay }
            .forEach { add(it.id to it.title) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { HelpTitle(if (gift == null) tr("Идея подарка") else tr("Подарок"), HelpTopic.GIFTS) },
        // Окно учитывает клавиатуру: сжимается над ней, а поле прокручивается к курсору.
        properties = KeyboardAwareDialog,
        modifier = Modifier.keyboardAware(),
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text(tr("Что подарить")) }, singleLine = true, keyboardOptions = SENTENCES)
                OutlinedTextField(price, { price = it }, label = { Text(tr("Цена")) }, singleLine = true)
                OutlinedTextField(
                    link,
                    { link = it },
                    label = { Text(tr("Ссылка")) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                Text(tr("Повод"), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PinFilterChip(selected = occasion == null, onClick = { occasion = null }, label = { Text(tr("Без повода")) })
                    occasions.forEach { (id, label) ->
                        PinFilterChip(selected = occasion == id, onClick = { occasion = id }, label = { Text(label) })
                    }
                }
                Text(tr("Статус"), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GiftStatus.entries.forEach { s ->
                        PinFilterChip(selected = s.name == statusName, onClick = { statusName = s.name }, label = { Text(s.title) })
                    }
                }
                if (gift != null) PinTextButton(onClick = { confirmDelete = true }) { Text(tr("Удалить"), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            PinTextButton(
                enabled = title.isNotBlank(),
                onClick = {
                    onSave(
                        RecordEdits.GiftDraft(
                            title = title,
                            personId = person.id,
                            occasionId = occasion,
                            price = price,
                            link = link,
                            status = GiftStatus.parse(statusName),
                            body = gift?.body ?: "",
                        ),
                    )
                },
            ) { Text(tr("Сохранить")) }
        },
        dismissButton = { PinTextButton(onClick = onDismiss) { Text(tr("Отмена")) } },
    )

    // Удаление — с вопросом, как у момента, списка и человека: отмены у него нет.
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            // В вопросе — название подарка как оно сохранено, а не то, что успели набрать в поле.
            title = { Text(tr("Удалить подарок «{0}»?", gift?.title.orEmpty())) },
            confirmButton = { PinTextButton(onClick = { confirmDelete = false; onDelete() }) { Text(tr("Удалить"), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { PinTextButton(onClick = { confirmDelete = false }) { Text(tr("Отмена")) } },
        )
    }
}
