exec 2>&1
mkdir -p /run/dbus /run/user/1000; chown tester /run/user/1000; dbus-daemon --system --fork 2>/dev/null
btvirt -L -l2 >/tmp/btvirt.log 2>&1 &
modprobe hid-generic; modprobe usbhid; sleep 1.5
/usr/libexec/bluetooth/bluetoothd -n -d >/w/btd.log 2>&1 &
sleep 2
cd /w/blood-control
cat > /tmp/user.sh <<'U'
export HOME=/home/tester XDG_RUNTIME_DIR=/run/user/1000 XDG_SESSION_TYPE=wayland LIBGL_ALWAYS_SOFTWARE=1 GSETTINGS_BACKEND=memory
pipewire >/dev/null 2>&1 & wireplumber >/dev/null 2>&1 &
mutter --headless --wayland --no-x11 --virtual-monitor 1920x1080 >/tmp/mutter.log 2>&1 &
until gdbus call --session -d org.gnome.Mutter.InputCapture -o /org/gnome/Mutter/InputCapture -m org.freedesktop.DBus.Peer.Ping >/dev/null 2>&1; do sleep 0.3; done
./blood-control run --adapter hci0 --name Laptop-Uji < /tmp/in > /tmp/run.txt 2>&1 & r=$!
until grep -q "push the pointer" /tmp/run.txt; do sleep 0.3; done
sleep 1
python3 tests/hand.py at:1000,500 0.3 move:20,0,110 0.8 move:5,3,40 0.5 down:29 tap:46 up:29 tap:115 btn:272:1 move:4,4,10 btn:272:0 0.3 wheel:1 0.2 scroll:0,25 0.3 move:-10,0,100 0.5
kill $r; wait $r; echo "exit $?" >> /tmp/run.txt; 
U
mkfifo -m 666 /tmp/in; (sleep 80 > /tmp/in &) 
python3 -c "import time" 
setpriv --reuid=1000 --regid=1000 --clear-groups dbus-run-session -- sh /tmp/user.sh >/tmp/user.txt 2>&1 & UU=$!
i=0; until grep -q "Settings" /tmp/run.txt 2>/dev/null; do sleep 0.3; i=$((i+1)); [ $i -gt 90 ] && break; done
python3 tests/host.py hci1 Laptop-Uji 25 > /tmp/host.txt 2>&1 & H=$!
i=0; until grep -q "press Enter" /tmp/run.txt; do sleep 0.3; i=$((i+1)); [ $i -gt 60 ] && break; done
echo > /tmp/in
wait $UU; sleep 0.5; kill $H; cat /tmp/run.txt; cat /tmp/host.txt; tail -5 /tmp/user.txt; dmesg | grep -i "hid\|input:" | tail -8
