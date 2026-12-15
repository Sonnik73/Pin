#!/usr/bin/env bash
# Проверка экрана ошибки (CrashReport, CrashActivity) на настоящем Android — внутри android-emulator-runner.
# Запускает workflow crash-screen.yml (вручную): сборка — с патчем crash-hooks.patch, приложение падает по команде из adb
# (системные свойства):
#   log.tag.PinSmokeStart — упасть при запуске приложения (PinApp.onCreate: неудачу ловит приложение);
#   log.tag.PinSmokeLater  — упасть на главном потоке через 8 секунд после запуска процесса, на открытом экране;
#   log.tag.PinSmokeGuard  — упасть до приложения, уже с обработчиком (CrashGuard);
#   log.tag.PinSmokeLater с окном, свёрнутым кнопкой «Домой», — падение в фоне.
# После падения на экране должен быть отчёт с кнопками, и кнопки должны работать: «Скопировать», «Отправить»,
# «Открыть Pin заново», «Закрыть». Код возврата 1 — что-то из этого не так. Снимки, журнал и окна — в launch-out/.
# Язык эмулятора — английский: надписи экрана из values-en.
# Системное окно «Pin keeps stopping» иногда закрывает экран ошибки (чаще на старых Android): сценарий его закрывает
# кнопкой «Close app» и записывает, было ли оно.
set -u
PKG=com.sonnik.pin
SCREEN="$PKG:crash"
OUT=launch-out
mkdir -p "$OUT"
FAILED=0

adb() { command timeout 60 adb "$@"; }  # ни один вызов не длиннее минуты

TO_APK=$(find dist -name "Pin-*.apk" 2>/dev/null | head -1)
[ -n "$TO_APK" ] || { echo "::error::Нет APK сборки в dist/"; exit 1; }
API=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
REL=$(adb shell getprop ro.build.version.release | tr -d '\r')
echo "Эмулятор: Android $REL (API $API); проверяем экран ошибки на $(basename "$TO_APK")"

shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/ui.xml" >/dev/null 2>&1; }
center() {  # $1 — regexp атрибутов узла (без учёта регистра); печатает центр первого узла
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
tap_node() {  # $1 — regexp атрибута (например text="Copy")
  dump
  local p
  p=$(center "$1") || { echo "  узла $1 на экране нет"; return 1; }
  adb shell input tap $p
}
top() { adb shell dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity' | head -1 | tr -d '\r'; }
alive() { [ -n "$(adb shell pidof "$1" | tr -d '\r')" ]; }
launch() { adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$PKG/.LauncherPin" >/dev/null 2>&1; }
grant() {  # Android 13+: уведомления сразу — системный вопрос не закрывает экран
  [ "$API" -ge 33 ] && adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1
  return 0
}
state() {  # $1 — подпись, $2 — имя снимка
  sleep 3
  echo "=== $1"
  echo "процесс приложения: $(adb shell pidof "$PKG" | tr -d '\r')"
  echo "процесс экрана ошибки: $(adb shell pidof "$SCREEN" | tr -d '\r')"
  echo "переднее окно: $(top)"
  shot "$2"
}
ok() { echo "  ok: $1"; }
bad() { echo "  ПРОВАЛ: $1"; echo "::error::Android $REL (API $API): $1"; FAILED=1; }
# Проверки — по выводу команды: «grep -c» печатает «0», когда ничего не нашёл, поэтому ноль — тоже «нет».
expect() { if [ -n "$2" ] && [ "$2" != "0" ]; then ok "$1"; else bad "$1"; fi; }  # что-то найдено — верно
refute() { if [ -z "$2" ] || [ "$2" = "0" ]; then ok "$1"; else bad "$1"; fi; }  # ничего не найдено — верно
# Фраза есть на экране (по снимку интерфейса): сколько узлов несут её в своём тексте.
on_screen() { dump; grep -c -F "$1" "$OUT/ui.xml"; }
report_visible() {  # $1 — строка из отчёта; отчёт ниже кнопок — при нужде прокручивается (Pixel 5: 1080×2340)
  local n
  n=$(on_screen "$1")
  if [ "$n" = "0" ]; then
    adb shell input swipe 540 1800 540 600 >/dev/null 2>&1
    n=$(on_screen "$1")
    adb shell input swipe 540 600 540 1800 >/dev/null 2>&1
  fi
  echo "$n"
}
report_end() {  # отчёт прокручен до конца: низ окна отчёта — над панелью навигации (Android 15 рисует окно от края до края)
  local H y i
  for i in 1 2 3; do adb shell input swipe 540 1900 540 300 600 >/dev/null 2>&1; sleep 1; done
  shot "$1"
  H=$(adb shell wm size | tr -d '\r' | grep -oE '[0-9]+$')
  dump
  y=$(grep -o 'resource-id="com.sonnik.pin:id/crash_report"[^>]*' "$OUT/ui.xml" | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -1 | sed -e 's/\]\[/,/' | tr -d '[]' | cut -d, -f4)
  for i in 1 2 3; do adb shell input swipe 540 600 540 1900 600 >/dev/null 2>&1; sleep 1; done
  echo "  конец отчёта: низ окна отчёта на $(( ${H:-0} - ${y:-0} )) px выше низа экрана (экран ${H} px)"
  [ -n "$y" ] && [ $((H - y)) -ge 100 ] && echo да
}
windows() {  # сколько окон экрана ошибки открыто
  adb shell dumpsys activity activities | grep -o "ActivityRecord{[0-9a-f]* u0 com.sonnik.pin/.CrashActivity" | sort -u | wc -l
}
one_window() { [ "$(windows)" = "1" ] && echo да; }
wait_screen() {  # до 30 секунд ждёт экран ошибки
  local i
  for i in $(seq 1 15); do top | grep -q "CrashActivity" && return 0; sleep 2; done
  return 1
}
system_dialog() {  # системное окно «Close app», если оно закрыло экран ошибки
  dump
  local p
  if p=$(center 'text="close app"'); then
    echo "  системное окно «Close app» закрыло экран ошибки — закрываем"
    shot "0-system-dialog"
    adb shell input tap $p
    sleep 2
  else
    echo "  системного окна «Close app» на экране нет"
  fi
}
app_open() { alive "$PKG" && top | grep -c "$PKG"; }
close_screen() {  # закрыть экран ошибки: системное окно, если оно закрыло, прокрутка наверх и «Close» — до пяти попыток
  local i
  for i in 1 2 3 4 5; do
    system_dialog
    tap_node 'text="Close"' && return 0
    adb shell input swipe 540 600 540 1800 >/dev/null 2>&1
    sleep 2
  done
  bad "кнопки «Close» нет на экране"
}

adb uninstall "$PKG" >/dev/null 2>&1
adb install "$TO_APK" | tail -1
grant

echo "### 1. Падение при запуске (как 1.17 и 1.18)"
adb shell setprop log.tag.PinSmokeStart DEBUG
launch
if wait_screen; then ok "после падения при запуске открылся экран ошибки"; else bad "после падения при запуске экран ошибки не открылся"; fi
system_dialog
state "после падения при запуске" "1-startup-crash"
expect "процесс экрана ошибки жив" "$(alive "$SCREEN" && echo да)"
expect "экран ошибки — переднее окно" "$(top | grep -c CrashActivity)"
expect "окно экрана ошибки одно" "$(one_window)"
expect "заголовок экрана" "$(on_screen "Pin stopped with an error")"
expect "отчёт на экране" "$(report_visible "PinSmoke: artificial crash at startup")"
expect "конец отчёта — над панелью навигации" "$(report_end "1b-report-end")"

echo "### Кнопки экрана"
if tap_node 'text="Copy"'; then sleep 2; state "после «Copy»" "2-copied"; else bad "кнопки «Copy» нет на экране"; fi
if tap_node 'text="Send"'; then
  sleep 3
  state "после «Send» — системное окно отправки" "3-share"
  refute "открылось системное окно отправки" "$(top | grep "com.sonnik.pin")"
  adb shell input keyevent 4
  sleep 2
  expect "после возврата — снова экран ошибки" "$(top | grep -c CrashActivity)"
else
  bad "кнопки «Send» нет на экране"
fi
if tap_node 'text="Open Pin again"'; then
  if wait_screen; then ok "«Open Pin again»: приложение упало снова — экран ошибки открыт"; else bad "«Open Pin again»: экран ошибки не открылся"; fi
  system_dialog
  state "после «Open Pin again» — приложение упало снова" "4-restart-again"
  expect "окно экрана ошибки по-прежнему одно" "$(one_window)"
  expect "отчёт на экране" "$(report_visible "PinSmoke: artificial crash at startup")"
else
  bad "кнопки «Open Pin again» нет на экране"
fi
close_screen
sleep 2
state "после «Close»" "5-closed"
refute "экран ошибки закрыт" "$(top | grep CrashActivity)"

echo "### 2. Падение во время работы — через 8 секунд после запуска"
adb shell setprop log.tag.PinSmokeStart INFO
adb shell setprop log.tag.PinSmokeLater DEBUG
adb shell am force-stop "$PKG"  # команды падения читаются при создании процесса — запускаем новый
launch
sleep 4
state "приложение открыто (до падения)" "6-running"
expect "приложение открыто и живо" "$(app_open)"
if wait_screen; then ok "после падения на открытом экране открылся экран ошибки"; else bad "после падения на открытом экране экран ошибки не открылся"; fi
system_dialog
state "после падения во время работы" "7-crash-while-running"
expect "отчёт на экране" "$(report_visible "PinSmoke: artificial crash while running")"
if tap_node 'text="Open Pin again"'; then
  sleep 4
  state "после «Open Pin again» — приложение открыто заново" "8-restarted"
  expect "приложение открыто заново" "$(app_open)"
else
  bad "кнопки «Open Pin again» нет на экране"
fi
# Команда падения ещё действует: через 8 секунд процесс упадёт снова — экран должен открыться снова и остаться одним.
if wait_screen; then ok "второе падение — экран ошибки открыт"; else bad "после второго падения экран ошибки не открылся"; fi
system_dialog
state "после второго падения" "9-crash-again"
expect "окно экрана ошибки одно на все падения" "$(one_window)"
close_screen

# До приложения (в провайдере, после обработчика): чаще всего обработчик открывает экран сразу; где система не даёт
# (процессу без окна), отчёт показывает следующее открытие приложения (окно приложения открывает экран вместо себя).
echo "### 3. Падение до приложения (в провайдере)"
adb shell setprop log.tag.PinSmokeLater INFO
adb shell setprop log.tag.PinSmokeGuard DEBUG
adb shell am force-stop "$PKG"  # команды падения читаются при создании процесса — запускаем новый
launch
sleep 6
system_dialog
state "после падения до приложения" "10-crash-before-app"
SHOWN=0
if top | grep -q CrashActivity; then
  SHOWN=1
  ok "обработчик открыл экран ошибки сразу"
  close_screen
else
  echo "  система не дала открыть экран из процесса без окна — отчёт покажет следующее открытие"
fi
adb shell setprop log.tag.PinSmokeGuard INFO
launch
if [ "$SHOWN" = "0" ]; then
  if wait_screen; then ok "следующее открытие показывает отчёт падения до приложения"; else bad "следующее открытие не показало отчёт падения до приложения"; fi
  system_dialog
  state "следующее открытие — отчёт прошлого падения" "11-report-on-next-launch"
  expect "отчёт на экране" "$(report_visible "PinSmoke: artificial crash before the app")"
  tap_node 'text="Open Pin again"' || bad "кнопки «Open Pin again» нет на экране"
fi
sleep 4
state "приложение открыто" "12-app-open"
expect "приложение открыто и живо" "$(app_open)"

# В фоне: окно свернули, через 8 секунд процесс упал. Из фона экран не открывают — отчёт показывает следующее открытие
# (на старых Android обработчик может открыть экран и из фона).
echo "### 4. Падение в фоне"
adb shell setprop log.tag.PinSmokeLater DEBUG
adb shell am force-stop "$PKG"  # команды падения читаются при создании процесса — запускаем новый
launch
sleep 3
adb shell input keyevent 3
sleep 9
system_dialog
state "после падения в фоне" "13-crash-in-background"
SHOWN=0
if top | grep -q CrashActivity; then
  SHOWN=1
  ok "обработчик открыл экран ошибки из фона"
  close_screen
else
  echo "  из фона экран не открылся — отчёт покажет следующее открытие"
fi
adb shell setprop log.tag.PinSmokeLater INFO
launch
if [ "$SHOWN" = "0" ]; then
  if wait_screen; then ok "следующее открытие показывает отчёт падения в фоне"; else bad "следующее открытие не показало отчёт падения в фоне"; fi
  system_dialog
  state "следующее открытие — отчёт падения в фоне" "14-report-after-background"
  expect "отчёт на экране" "$(report_visible "PinSmoke: artificial crash while running")"
  tap_node 'text="Open Pin again"' || bad "кнопки «Open Pin again» нет на экране"
fi
sleep 4
state "приложение открыто" "15-app-open"
expect "приложение открыто и живо" "$(app_open)"

adb logcat -d -v threadtime > "$OUT/logcat.txt"
adb logcat -d -b crash -v threadtime > "$OUT/crash.txt"
adb shell dumpsys activity activities > "$OUT/activities.txt"
adb shell dumpsys activity lastanr > "$OUT/lastanr.txt" 2>/dev/null
adb shell dumpsys package "$PKG" > "$OUT/package.txt"

if [ "$FAILED" != "0" ]; then
  echo "::error::Android $REL (API $API) — экран ошибки работает не полностью (провалы перечислены выше)"
  exit 1
fi
echo "Android $REL (API $API) — экран ошибки работает: отчёт на экране, кнопки действуют"
