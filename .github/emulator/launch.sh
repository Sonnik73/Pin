#!/usr/bin/env bash
# Запуск настоящего APK на эмуляторе Android — проверка сборки (внутри android-emulator-runner).
# Если скачан предыдущий выпуск (Pin-<старая>.apk рядом): поставить его, открыть, обновить новым поверх, открыть снова.
# Затем поставить новый начисто и открыть. Снимки экрана, журнал падений и состояние окон — в launch-out/.
# Код возврата 1 — за сессию было падение или после запуска процесс приложения не жив.
#
# Зачем: юнит-тесты гоняют неупакованный код на JVM, где другие регулярные выражения (Android — ICU) и края системы.
# 1.17 и 1.18 не открывались ни на одном телефоне, а сборка была зелёной.
set -u
PKG=com.sonnik.pin
OUT=launch-out
mkdir -p "$OUT"

adb() { command timeout 60 adb "$@"; }  # ни один вызов не длиннее минуты: на старых Android «am start -W» мог ждать вечно

TO_APK=$(find dist -name "Pin-*.apk" 2>/dev/null | head -1)
[ -n "$TO_APK" ] || { echo "::error::Нет APK сборки в dist/"; exit 1; }
TO=$(basename "$TO_APK" .apk | sed 's/^Pin-//')
FROM_APK=$(ls Pin-*.apk 2>/dev/null | head -1 || true)
API=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
REL=$(adb shell getprop ro.build.version.release | tr -d '\r')
echo "Эмулятор: Android $REL (API $API); проверяем $TO${FROM_APK:+ поверх $(basename "$FROM_APK" .apk | sed 's/^Pin-//')}"

# После потери эмулятора бессмысленно ждать по минуте каждого следующего вызова adb.
require_device() {
  if [ "$(command timeout 10 adb get-state 2>/dev/null)" != "device" ]; then
    free -m
    df -h "$HOME"
    echo "::error::Эмулятор Android $REL отключился от adb на этапе «$1»"
    exit 1
  fi
}

launch() { adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$PKG/.LauncherPin" 2>&1 | tr -d '\r'; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
state() {  # $1 — подпись, $2 — имя снимка
  sleep 5
  echo "=== $1"
  require_device "$1"
  local pid
  pid=$(adb shell pidof "$PKG" | tr -d '\r')
  if [ -z "$pid" ]; then require_device "$1"; fi
  echo "процесс: $pid"
  echo "переднее окно: $(adb shell dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity' | head -2 | tr -d '\r')"
  echo "падений за сессию: $(adb logcat -d -b crash | grep -c 'FATAL EXCEPTION')"
  shot "$2"
}
dump() {
  # При неудачном снимке нельзя принять старое дерево за результат обновления.
  adb shell rm -f /sdcard/ui.xml &&
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 &&
    adb pull /sdcard/ui.xml "$OUT/ui.xml" >/dev/null 2>&1 && test -s "$OUT/ui.xml"
}
center() {  # $1 — regexp атрибутов узла (без учёта регистра: системные окна пишут «ALLOW»); печатает центр первого узла
  local b
  b=$(grep -oi "<node[^>]*$1[^>]*" "$OUT/ui.xml" | head -1 | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]' | head -1)
  [ -n "$b" ] || return 1
  # Границы «[42,829][523,941]»: x1 42, y1 829, x2 523, y2 941.
  local x1 x2 y1 y2
  IFS=',' read -r x1 y1 y2 <<< "${b:1}"
  x2=${y1#*][}
  y1=${y1%%]*}
  echo $(( (x1 + x2) / 2 )) $(( (y1 + ${y2%]}) / 2 ))
}
tap_node() {  # $1 — regexp атрибута (например text="OK")
  local p
  p=$(center "$1") || { echo "узла $1 на экране нет"; return 1; }
  adb shell input tap $p
}
grant() {  # Android 13+: разрешение на уведомления сразу — системный вопрос не закрывает экран (снимок экрана под ним не читается)
  [ "$API" -ge 33 ] && adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1
  return 0
}
dismiss() {  # закрыть «Что нового» и предложение обновиться до начала ввода
  local i
  for i in 1 2 3 4 5; do
    if dump; then
      # При проверке после публикации прежний Pin уже предлагает скачать новый выпуск.
      # Откладываем загрузку, чтобы обновление по-прежнему устанавливал сценарий через adb.
      if grep -q 'text="New version of Pin"' "$OUT/ui.xml"; then
        tap_node 'text="Later"'
      elif grep -q 'text="Новая версия Pin"' "$OUT/ui.xml"; then
        tap_node 'text="Позже"'
      elif center 'class="android.widget.EditText"' >/dev/null; then
        break
      else
        tap_node 'text="OK"'
      fi
    fi
    sleep 2
  done
  sleep 2
}
add_tasks() {  # несколько задач строкой быстрого добавления — чтобы в базе были записи, сделанные прежней версией
  local text p word space
  local -a words
  for text in "Plan the trip" "Read the report" "Call John at 5pm" "Buy milk"; do
    echo "Ввод тестовой задачи «$text»"
    dump || { require_device "поле ввода"; continue; }
    p=$(center 'class="android.widget.EditText"') || { echo "строки быстрого добавления нет"; break; }
    # После Enter строка быстрого ввода остаётся в фокусе. Повторный клик может попасть в подсказки.
    if ! grep -q '<node[^>]*class="android.widget.EditText"[^>]*focused="true"' "$OUT/ui.xml"; then
      adb shell input tap $p || exit 1
      sleep 1
    fi
    if [ "$API" = "34" ]; then
      # Дать интерфейсу отрисовать подсказки между словами.
      read -ra words <<< "$text"
      space=""
      for word in "${words[@]}"; do
        echo "Ввод слова «$word»"
        adb shell input text "$space$word" || exit 1
        space="%s"
        sleep 0.3
      done
    else
      adb shell input text "$(echo "$text" | sed 's/ /%s/g')" || exit 1
    fi
    sleep 1
    echo "Сохранение «$text»"
    adb shell input keyevent 66 || exit 1
    sleep 2
  done
}

check_tasks() {
  local text attempt missing p x y
  # Клавиатура перекрывает нижнюю часть списка, но в разметке видны полные границы.
  if adb shell dumpsys input_method | grep -q 'mInputShown=true'; then
    adb shell input keyevent KEYCODE_BACK || exit 1
    sleep 1
  fi
  for attempt in 1 2 3; do
    if dump; then
      cp "$OUT/ui.xml" "$OUT/$1-update.xml" || exit 1
      missing=""
      for text in "Buy milk" "Call John" "Read the report" "Plan the trip"; do
        grep -Fq "text=\"$text\"" "$OUT/ui.xml" || missing="$missing «$text»"
      done
      if [ -z "$missing" ]; then
        echo "$2 видны все четыре задачи"
        return 0
      fi
      echo "$2 не найдены задачи: $missing"
      # Праздники под строкой ввода сдвигают последние задачи за край экрана.
      # После прокрутки проверяем все четыре названия заново в одном снимке.
      if [ "$attempt" -lt 3 ] && p=$(center 'class="android.view.View"[^>]*scrollable="true"'); then
        read -r x y <<< "$p"
        echo "Прокручиваем список вверх от середины экрана"
        adb shell input swipe "$x" "$y" "$x" "$((y / 2))" 400 || exit 1
      fi
    fi
    sleep 2
  done
  shot "$1-missing-tasks"
  echo "::error::$2 не подтверждена сохранность четырёх задач"
  exit 1
}

if [ -n "$FROM_APK" ]; then
  FROM=$(basename "$FROM_APK" .apk | sed 's/^Pin-//')
  echo "### Ставим $FROM"
  adb install -r "$FROM_APK" || exit 1
  grant
  launch
  state "после установки $FROM" "1-from-first"
  dismiss  # окно «Что нового» закрывает строку быстрого добавления
  add_tasks
  if [ "$API" = "34" ]; then check_tasks before "До обновления"; fi
  state "$FROM после добавления задач" "2-from-tasks"
  adb shell input keyevent 3
  sleep 2
  echo "### Обновляем до $TO поверх"
  adb install -r "$TO_APK" || exit 1
else
  echo "### Предыдущего выпуска нет — только свежая установка"
  adb uninstall "$PKG" >/dev/null 2>&1
  echo "### Ставим $TO"
  adb install "$TO_APK" || exit 1
fi
grant
# С этого момента считаются падения: прежний выпуск мог падать сам (1.17 и 1.18 не открывались) — проверяется новый.
adb logcat -c
launch | tee "$OUT/first-start.txt"
state "после запуска $TO — первый запуск" "3-to-first"
sleep 2
dismiss
sleep 2
state "$TO после закрытия окон" "4-to-after-ok"
if [ "$API" = "34" ] && [ -n "$FROM_APK" ]; then
  check_tasks after "После обновления"
  elapsed=$(awk '/^TotalTime:/ {print $2; exit}' "$OUT/first-start.txt")
  adb shell dumpsys meminfo "$PKG" > "$OUT/memory.txt"
  pss=$(awk '/TOTAL PSS:/ {print $3; exit}' "$OUT/memory.txt")
  if ! [[ "$elapsed" =~ ^[1-9][0-9]*$ && "$pss" =~ ^[1-9][0-9]*$ ]]; then
    echo "::error::Не удалось измерить запуск после обновления или память на API 34"
    exit 1
  fi
  printf '{"start_ms":%s,"pss_kib":%s}\n' "$elapsed" "$pss" > "$OUT/android.json"
fi
for i in 1 2; do
  adb shell input keyevent 3
  sleep 2
  launch > "$OUT/return-start.txt"
  state "$TO — запуск $((i + 1))" "5-to-relaunch-$i"
done
adb shell input keyevent 3
sleep 2
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
state "$TO — запуск, как с рабочего стола" "6-to-monkey"

# Проба после обязательных проверок обновления и запуска, до чистой установки.
# Добавляем строки один раз в тестовый профиль. На четырёх задачах с закрытой
# клавиатурой список может целиком помещаться на экране.
seed_scroll() {
  local i
  dump && tap_node 'class="android.widget.EditText"' || return 1
  sleep 2
  for i in $(seq 1 24); do
    # Подготовка данных вне замера. Как выше в add_tasks, даём устройству
    # обработать ввод до Enter. Ввод в одном кадре проверяют тесты обоих полей.
    adb shell "input text scrollrow$i && sleep 1 && input keyevent 66" || return 1
    sleep 1
  done
  sleep 2
}

# Каждая версия стартует заново с тем же профилем и без перезапуска эмулятора.
search_frames() {
  local prefix=$1 i
  adb shell am force-stop "$PKG" || return 1
  launch > "$OUT/${prefix}cold-start.txt"
  sleep 4
  dump && tap_node 'content-desc="Search and all entries"' || return 1
  sleep 2
  adb shell am instrument -w com.sonnik.pinprobe/.SearchProbe > "$OUT/${prefix}search.txt" 2>&1
  grep 'search_ms=' "$OUT/${prefix}search.txt" || echo "::warning::Нет замера поиска в ${prefix}search.txt"
  sleep 1
  if adb shell dumpsys input_method | grep -q 'mInputShown=true'; then
    adb shell input keyevent KEYCODE_BACK
    sleep 2
  fi
  dump && center 'class="android.widget.EditText"' > /dev/null || return 1
  cp "$OUT/ui.xml" "$OUT/${prefix}list.xml"
  grep -o 'text="Found: [0-9]*"' "$OUT/ui.xml" || echo "::warning::Нет счётчика записей"
  # Прогреваем строки и сохраняем доказательство сдвига. Снимки вне измеряемого интервала.
  adb shell input swipe 530 1750 530 530 420 || return 1
  sleep 2
  dump && cp "$OUT/ui.xml" "$OUT/${prefix}moved.xml"
  adb shell input swipe 530 530 530 1750 420 || return 1
  sleep 2
  for i in 1 2 3 4 5; do
    adb shell dumpsys gfxinfo "$PKG" reset >/dev/null
    adb shell input swipe 530 1750 530 530 420 || return 1
    sleep 1
    adb shell input swipe 530 530 530 1750 420 || return 1
    sleep 1
    adb shell dumpsys gfxinfo "$PKG" framestats > "$OUT/${prefix}scroll-$i.txt"
  done
}

# Тот же профиль с четырьмя проверенными задачами. После обновления процесс
# может уже работать. После force-stop ожидаем именно холодный запуск.
measure_startup() {
  local build apk trial order phase result ms state
  local report="$OUT/startup.tsv"
  cp build/startup-input/revisions.txt "$OUT/startup-revisions.txt" || return 1
  printf 'round\trevision\tphase\tstate\tms\n' > "$report"
  trial=0
  for order in '2 1 0' '1 0 2' '0 2 1' '2 0 1' '0 1 2' '1 2 0'; do
    trial=$((trial+1))
    for build in $order; do
      apk=$TO_APK
      if [ "$build" != 0 ]; then
        apk=$(find "build/startup-input/$build" -name 'Pin-*.apk' | head -1)
      fi
      adb shell input keyevent 3 || return 1
      sleep 2
      adb install -r "$apk" || return 1
      grant
      for phase in update cold; do
        if [ "$phase" = cold ]; then
          adb shell am force-stop "$PKG" || return 1
        fi
        result=$(launch)
        ms=$(awk '/^TotalTime:/ {print $2; exit}' <<< "$result")
        state=$(awk '/^LaunchState:/ {print $2; exit}' <<< "$result")
        if ! [[ "$ms" =~ ^[1-9][0-9]*$ ]] || ! grep -q '^Status: ok' <<< "$result" ||
            { [ "$phase" = cold ] && [ "$state" != COLD ]; }; then
          echo "::error::Не удалось измерить запуск $build $phase. $result"
          return 1
        fi
        printf '%s\t%s\t%s\t%s\t%s\n' "$trial" "$build" "$phase" "$state" "$ms" >> "$report"
        sleep 3
        adb shell pidof "$PKG" >/dev/null || return 1
      done
    done
  done
  check_tasks startup "После замеров запуска"
}

if [ "$API" = "34" ] && [ -n "$FROM_APK" ] && [ "${GITHUB_REF:-}" = "refs/heads/dev" ]; then
  if [ -f build/startup-input/revisions.txt ]; then
    measure_startup || exit 1
  fi
  if [ -s "$RUNNER_TEMP/probe.apk" ] && adb install -r "$RUNNER_TEMP/probe.apk"; then
    seed_scroll || echo "::warning::Не удалось заполнить список для замера прокрутки"
    search_frames "" || echo "::warning::Не удалось измерить поиск текущей сборки"
    if [ -s "$RUNNER_TEMP/compare-run" ]; then
      previous=$(find "$RUNNER_TEMP/prior" -name 'Pin-*.apk' | head -1)
      # Android разрешает замену только при совпадении подписи и подходящем коде версии.
      if [ -s "$previous" ] && adb install -r "$previous"; then
        cp "$RUNNER_TEMP/compare-run" "$OUT/"
        search_frames "prior-" || echo "::warning::Не удалось измерить поиск исходной сборки"
      fi
    fi
    adb uninstall com.sonnik.pinprobe
  fi
fi

if [ -n "$FROM_APK" ]; then
  echo "### Ставим $TO начисто (язык системы — английский)"
  # На API 34 отложенное удаление прежней задачи могло завершить уже новый
  # процесс с тем же именем. Закрываем окно до удаления и даём системе закончить очистку.
  adb shell am force-stop "$PKG" || exit 1
  adb uninstall "$PKG" || exit 1
  sleep 2
  adb install "$TO_APK" || exit 1
  grant
  launch
  sleep 2
  dismiss
  sleep 2
  state "свежая установка $TO после закрытия окон" "8-fresh-after-ok"
fi

adb logcat -d -v threadtime > "$OUT/logcat.txt"
adb logcat -d -b crash -v threadtime > "$OUT/crash.txt"
adb shell dumpsys activity activities > "$OUT/activities.txt"
adb shell dumpsys activity lastanr > "$OUT/lastanr.txt" 2>/dev/null
adb shell dumpsys package "$PKG" > "$OUT/package.txt"

fatal=$(adb logcat -d -b crash | grep -c 'FATAL EXCEPTION')
alive=$(adb shell pidof "$PKG" | tr -d '\r' | wc -w)
if [ "$fatal" != "0" ] || [ "$alive" = "0" ]; then
  echo "::error::Android $REL (API $API) — падений за сессию: $fatal; процесс после запуска жив: $alive"
  grep -A12 -m1 'FATAL EXCEPTION' "$OUT/crash.txt" | cut -c1-200 | while IFS= read -r line; do echo "::error::$line"; done
  exit 1
fi
echo "Android $REL (API $API) — без падений, приложение открыто"
