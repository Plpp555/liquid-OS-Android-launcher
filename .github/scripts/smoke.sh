#!/usr/bin/env bash
# エミュレータ上でランチャーを起動して主要画面のスクリーンショットとクラッシュログを出力する。
set -u
source "$(dirname "$0")/smoke_lib.sh"

setup_app
shot 01_onboarding 2
dump_texts onboarding
tap_text "Get Started"
shot 02_home 4
dump_texts home

# 初回案内の直後に右スワイプで今日の表示へ移れるか (API 23 で失敗したため、API 34 でも確認する)
sleep 2
adb shell input swipe 150 1300 900 1300 250
shot 02b_today_after_onboarding 3
dump_texts today_after_onboarding
adb shell input keyevent KEYCODE_HOME
sleep 2

adb shell input swipe 900 1300 150 1300 250
shot 03_page2 3

adb shell input keyevent KEYCODE_HOME
sleep 2
adb shell input swipe 150 1300 900 1300 250
shot 04_today 3
dump_texts today

adb shell input keyevent KEYCODE_HOME
sleep 2
for i in 1 2 3 4 5 6; do adb shell input swipe 900 1300 150 1300 200; sleep 1; done
shot 05_library 3
dump_texts library

adb shell input keyevent KEYCODE_HOME
sleep 2
adb shell input swipe 400 700 400 1600 300
sleep 2
adb shell input text "set"
shot 06_spotlight 3
dump_texts spotlight
adb shell input keyevent KEYCODE_BACK
adb shell input keyevent KEYCODE_BACK
adb shell input keyevent KEYCODE_HOME
sleep 2

long_press_text "Settings"
SHOT_WIDTH=720 shot 07_context_menu 2
dump_texts menu
tap_text "Edit Home Screen"
shot 08_edit_mode 2
tap_text "Done"
sleep 1

adb shell input swipe 980 220 980 1400 300
SHOT_WIDTH=720 shot 09_control_center 3
dump_texts control_center
adb shell input keyevent KEYCODE_BACK
sleep 1

adb shell am start -W -n "$PKG/com.aa.launcher.settings.SettingsActivity"
shot 10_settings 4
dump_texts settings
tap_text "App Icons"
shot 11_settings_icons 3
tap_text "Tinted"
adb shell input keyevent KEYCODE_BACK
sleep 1
adb shell input keyevent KEYCODE_BACK
adb shell input keyevent KEYCODE_HOME
shot 12_home_tinted 4

# 写真壁紙の位置調整
crop_photo_test 13_photo

# 設定の「バージョン」(LiqLass Launcher の見出し) と「アップデート」(GitHub Releases の最新版と比べる)
adb shell am start -W -f 0x10008000 -n "$PKG/com.aa.launcher.settings.SettingsActivity" --es route version
SHOT_WIDTH=720 shot 14_version 5
dump_texts version
adb shell am start -W -f 0x10008000 -n "$PKG/com.aa.launcher.settings.SettingsActivity" --es route update
SHOT_WIDTH=720 shot 15_update 5
dump_texts update

# 外観: Liquid Glass のスイッチとスライダー。押している途中 (つまみがレンズになる) も撮る
adb shell am start -W -f 0x10008000 -n "$PKG/com.aa.launcher.settings.SettingsActivity" --es route appearance
SHOT_WIDTH=720 shot 16_appearance 4
dump_texts appearance
CLEAR=$(find_text_retry "Clear")
TINTED=$(find_text_retry "Tinted")
if [ -n "$CLEAR" ] && [ -n "$TINTED" ]; then
  read -r cx cy <<< "$CLEAR"
  read -r tx _ <<< "$TINTED"
  # 透明度 0.3 のつまみを押して右へ少し動かす
  kx=$(( cx + (tx - cx) * 3 / 10 ))
  SHOT_WIDTH=720 hold_and_shot 17_slider_pressed "$kx" "$cy" "$(( kx + 120 ))" "$cy" 2500
fi
TITLE=$(find_text_retry "Liquid Glass switches & sliders")
if [ -n "$TITLE" ]; then
  read -r _ sy <<< "$TITLE"
  W=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1 | cut -dx -f1)
  DPI=$(adb shell wm density | grep -o '[0-9]*' | tail -1)
  sx=$(( W - (16 + 32) * DPI / 160 ))
  # 押したまま (離すとオフになる)。離した後は従来のスイッチになるので撮ってから元に戻す
  SHOT_WIDTH=720 hold_and_shot 18_switch_pressed "$sx" "$sy" "$sx" "$sy" 1500
  SHOT_WIDTH=720 shot 19_controls_off 2
  adb shell input tap "$sx" "$sy"
  sleep 1
fi

adb shell input keyevent KEYCODE_BACK
sleep 1
adb shell input keyevent KEYCODE_BACK
sleep 1
adb shell input keyevent KEYCODE_BACK
adb shell input keyevent KEYCODE_HOME

print_logs
