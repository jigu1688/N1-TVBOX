#!/system/bin/sh
# Trigger low-power sleep on Phicomm N1 safely
# Short delay avoids remote KEY_UP immediately waking the box back up
sleep 0.5
/system/bin/input keyevent 223
