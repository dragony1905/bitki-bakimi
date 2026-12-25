#!/bin/bash
# Emülatörde Bitki Bakımı'nı kurar; bitki ekler, sular, not yazar, ayarları açar;
# ekran görüntüsü, arayüz dökümü ve çökme kaydı toplar.
set -u
OUT=smoke-out; mkdir -p $OUT
adb root || true; sleep 4; adb wait-for-device
adb install -r -g app/build/outputs/apk/debug/app-debug.apk 2>&1 | tee $OUT/install.txt
adb logcat -c
P=com.dragony.bitkibakimi
log() { echo "$*" | tee -a $OUT/steps.txt; }
shot() { sleep "$2"; adb exec-out screencap -p > $OUT/$1.png; }
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb exec-out cat /sdcard/ui.xml > $OUT/ui.xml; }
# center of the first node matching attr=value; optional 3rd arg = x fraction inside the node
bounds_of() {
  python3 - "$1" "$2" "${3:-0.5}" <<'PY'
import re,sys,xml.etree.ElementTree as ET
attr,val,fx=sys.argv[1],sys.argv[2],float(sys.argv[3])
try: root=ET.parse('smoke-out/ui.xml').getroot()
except Exception: sys.exit(0)
for n in root.iter('node'):
    v=n.get(attr,'')
    if v==val or (attr=='text' and v.strip()==val):
        m=re.findall(r'\d+',n.get('bounds',''))
        if len(m)==4:
            x1,y1,x2,y2=map(int,m); print(int(x1+(x2-x1)*fx),(y1+y2)//2); break
PY
}
tap_attr() { dump; local b; b=$(bounds_of "$1" "$2" "${3:-0.5}"); if [ -n "$b" ]; then adb shell input tap $b; log "tap $1=$2 at $b"; else log "NOT FOUND $1=$2"; fi; }
tap_id() { tap_attr resource-id "$P:id/$1" "${2:-0.5}"; }
tap_text() { tap_attr text "$1"; }
text_of() { dump; python3 - "$P:id/$1" <<'PY'
import sys,xml.etree.ElementTree as ET
r=ET.parse('smoke-out/ui.xml').getroot()
for n in r.iter('node'):
    if n.get('resource-id')==sys.argv[1]: print(repr(n.get('text'))); break
PY
}
exists_id() { dump; grep -q "resource-id=\"$P:id/$1\"" smoke-out/ui.xml; }
exists_text() { dump; grep -q "text=\"$1\"" smoke-out/ui.xml; }
SZ=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1); W=${SZ%x*}; H=${SZ#*x}
log "screen $W x $H"
swipe_up() { adb shell input swipe $((W/2)) $((H*3/4)) $((W/2)) $((H/4)) 400; sleep 1; }
swipe_down() { adb shell input swipe $((W/2)) $((H/4)) $((W/2)) $((H*3/4)) 400; sleep 1; }
find_id() { for i in 1 2 3 4 5 6; do if exists_id "$1"; then return 0; fi; swipe_up; done; log "NOT FOUND after scroll $1"; return 1; }
hide_kb() { if adb shell dumpsys input_method | grep -q "mInputShown=true"; then adb shell input keyevent 4; sleep 1; log "keyboard hidden"; fi; }
clear_field() { adb shell input keyevent 123; for i in $(seq 1 30); do adb shell input keyevent 67; done; }
type_in() { tap_id "$1"; sleep 1; clear_field; adb shell input text "$(echo "$2" | sed 's/ /%s/g')"; sleep 1; log "typed into $1 -> $(text_of $1)"; }
crashed() { adb logcat -d -b crash | grep -q "$P" && log "!!! CRASH seen after: $1"; }

for mode in no yes; do
  adb shell pm clear $P >> $OUT/steps.txt 2>&1
  if [ $mode = yes ]; then adb shell cmd locale set-app-locales $P --locales tr >> $OUT/steps.txt 2>&1; fi
  adb shell cmd uimode night $mode; sleep 2
  adb shell am start -W -n $P/.ui.MainActivity >> $OUT/steps.txt 2>&1
  shot empty-$mode 5
  # 1) plant from a preset
  tap_id bitki_main_empty_add; shot edit-new-$mode 3
  tap_id bitki_edit_preset; shot preset-sheet-$mode 2
  if [ $mode = yes ]; then type_in bitki_preset_search "orki"; else type_in bitki_preset_search "orch"; fi
  hide_kb; shot preset-search-$mode 1
  tap_id bitki_preset_item; shot edit-preset-$mode 2
  type_in bitki_edit_name "Salon Orkide"
  hide_kb
  type_in bitki_edit_room "Salon"
  hide_kb; shot edit-filled-$mode 1
  find_id bitki_edit_water && tap_id bitki_edit_water 0.3; shot water-dialog-$mode 2
  clear_field; adb shell input text 5; sleep 1; log "water typed: $(text_of bitki_dlg_number_input)"
  tap_id bitki_dlg_ok; sleep 2
  find_id bitki_edit_last_water; shot edit-care-$mode 1
  if [ $mode = yes ]; then tap_text "2 gün önce"; else tap_text "2 days ago"; fi
  find_id bitki_edit_note && type_in bitki_edit_note "Haftada bir kontrol"
  hide_kb; shot edit-bottom-$mode 1
  tap_id bitki_edit_save; shot main-1-$mode 3; crashed "save 1"
  # Android 13+ asks for notifications once the first plant exists
  if exists_text "Allow"; then tap_text "Allow"; sleep 2; fi
  # 2) plant by typing only, never watered
  tap_id bitki_main_add; sleep 3
  type_in bitki_edit_name "Kaktus"
  hide_kb
  type_in bitki_edit_species "Kaktuscuk"
  hide_kb
  find_id bitki_edit_last_water
  if [ $mode = yes ]; then tap_text "Hiç"; else tap_text "Never"; fi
  tap_id bitki_edit_save; sleep 3
  # 3) third, never watered too
  tap_id bitki_main_add; sleep 3
  type_in bitki_edit_name "Feslegen"
  hide_kb
  find_id bitki_edit_last_water
  if [ $mode = yes ]; then tap_text "Hiç"; else tap_text "Never"; fi
  tap_id bitki_edit_save; shot today-$mode 3; crashed "save 3"
  swipe_up; shot today2-$mode 1; swipe_down; swipe_down
  tap_id bitki_task_done; shot task-done-$mode 2
  if exists_id bitki_main_water_all; then tap_id bitki_main_water_all; shot water-all-$mode 2; fi
  shot today-after-$mode 2; crashed "today"
  # plants tab
  tap_id bitki_main_tabs 0.75; shot plants-$mode 2
  type_in bitki_main_search "kak"
  hide_kb; shot search-$mode 1
  tap_id bitki_main_search_clear; sleep 1; hide_kb
  tap_id bitki_main_sort; shot sort-$mode 2; adb shell input keyevent 4; sleep 1
  tap_id bitki_card_title; shot plant-$mode 3; crashed "plant"
  tap_id bitki_plant_water; shot plant-watered-$mode 2
  tap_id bitki_plant_feed; sleep 2
  find_id bitki_plant_more_care && tap_id bitki_plant_more_care; shot more-care-$mode 2
  if [ $mode = yes ]; then tap_text "Not"; else tap_text "Note"; fi
  sleep 2; type_in bitki_plant_note_input "Yeni yaprak cikti"
  tap_id bitki_plant_note_save; sleep 2; hide_kb
  swipe_up; shot plant-history-$mode 1; swipe_up; shot plant-history2-$mode 1
  swipe_down; swipe_down; swipe_down
  tap_id bitki_plant_edit; shot plant-edit-$mode 3
  adb shell input keyevent 4; sleep 2; adb shell input keyevent 4; sleep 2
  shot plants-after-$mode 2; crashed "plants"
  # settings
  tap_id bitki_main_settings; shot settings-$mode 4
  find_id bitki_set_remind_time && tap_id bitki_set_remind_time; shot time-dialog-$mode 2
  type_in bitki_set_time_hh "08"
  type_in bitki_set_time_mm "30"
  hide_kb; tap_id bitki_set_time_ok; sleep 2
  find_id bitki_set_seasonal && tap_id bitki_set_seasonal; sleep 1
  shot settings2-$mode 1
  find_id bitki_set_test && tap_id bitki_set_test; sleep 2
  swipe_up; shot settings3-$mode 1; swipe_up; shot settings4-$mode 1
  adb shell input keyevent 4; sleep 2
  shot main-season-$mode 2
  adb shell cmd statusbar expand-notifications; shot notif-$mode 2; adb shell cmd statusbar collapse; sleep 1
  crashed "settings"
  adb shell am force-stop $P; sleep 2
done
adb logcat -d -b crash > $OUT/crash.txt
adb logcat -d '*:E' > $OUT/errors.txt
adb logcat -d > $OUT/full.txt
echo "--- crash buffer ---"; head -150 $OUT/crash.txt
grep -iE "bitkibakimi|AndroidRuntime|FATAL" $OUT/full.txt | head -80
grep -E "typed|NOT FOUND|CRASH" $OUT/steps.txt
