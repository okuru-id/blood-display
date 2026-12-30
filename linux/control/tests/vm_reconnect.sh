exec 2>&1
mkdir -p /run/dbus /run/user/1000; chown tester /run/user/1000; dbus-daemon --system --fork 2>/dev/null
mount -t debugfs d /sys/kernel/debug 2>/dev/null
btvirt -L -l2 >/tmp/btvirt.log 2>&1 &
modprobe hid-generic; sleep 1.5
/usr/libexec/bluetooth/bluetoothd -n -d >/w/btd.log 2>&1 &
sleep 2
btmgmt --index 0 read-sysconfig 2>&1 | grep -iE "0x0017|0x0018|0x0019|0x001a|Conn|superv" | head
timeout 5 btmgmt --index 0 set-sysconfig -v 0017:2:0c00 0018:2:0c00 0019:2:0000 001a:2:2c01 </dev/null; echo "set rc $?"
cat /sys/kernel/debug/bluetooth/hci0/conn_min_interval /sys/kernel/debug/bluetooth/hci0/conn_max_interval /sys/kernel/debug/bluetooth/hci0/supervision_timeout
btmon -w /w/bt.snoop >/dev/null 2>&1 &
cd /w/blood-control
cat > /tmp/user.sh <<'U'
export HOME=/home/tester XDG_RUNTIME_DIR=/run/user/1000 XDG_SESSION_TYPE=wayland LIBGL_ALWAYS_SOFTWARE=1 GSETTINGS_BACKEND=memory
pipewire >/dev/null 2>&1 & 
mutter --headless --wayland --no-x11 --virtual-monitor 1920x1080 >/tmp/mutter.log 2>&1 &
until gdbus call --session -d org.gnome.Mutter.InputCapture -o /org/gnome/Mutter/InputCapture -m org.freedesktop.DBus.Peer.Ping >/dev/null 2>&1; do sleep 0.3; done
(cat /tmp/in | ./blood-control run --adapter hci0 --name Laptop-Uji > /tmp/run.txt 2>&1) & 
while [ ! -e /tmp/again ]; do sleep 0.2; done
pkill -TERM -x blood-control; sleep 1.5; echo "=== second run, already paired" >> /tmp/run.txt
./blood-control run --adapter hci0 --name Laptop-Uji < /dev/null >> /tmp/run.txt 2>&1 & r=$!
while [ ! -e /tmp/stop ]; do sleep 0.2; done; kill $r; wait $r; echo "exit $?" >> /tmp/run.txt
U
mkfifo -m 666 /tmp/in; (sleep 80 > /tmp/in &) 
w() { i=0; until [ $(grep -c "$1" /tmp/run.txt 2>/dev/null || echo 0) -ge $2 ]; do sleep 0.2; i=$((i+1)); [ $i -gt ${3:-75} ] && { echo "TIMEOUT waiting for: $1 x$2"; break; }; done; }
setpriv --reuid=1000 --regid=1000 --clear-groups dbus-run-session -- sh /tmp/user.sh >/tmp/user.txt 2>&1 & UU=$!
w Settings 1
python3 tests/host.py hci1 Laptop-Uji 45 > /tmp/host.txt 2>&1 & H=$!
w "press Enter" 1; echo > /tmp/in; w "is connected" 1; sleep 2
touch /tmp/again; w "is connected" 2; sleep 1
D=$(busctl tree org.bluez --list | grep hci1/dev_00_AA_01_00_00_00$); 
echo "=== host disconnects" >> /tmp/run.txt; busctl call org.bluez $D org.bluez.Device1 Disconnect; sleep 1.5; busctl call org.bluez $D org.bluez.Device1 Connect; w "is connected" 3
echo "=== bluetooth off and on" >> /tmp/run.txt; busctl set-property org.bluez /org/bluez/hci0 org.bluez.Adapter1 Powered b false; sleep 2; busctl set-property org.bluez /org/bluez/hci0 org.bluez.Adapter1 Powered b true; w "waiting for BlueZ 5.85$" 3; busctl call org.bluez $D org.bluez.Device1 Connect; w "is connected" 4
touch /tmp/stop; wait $UU; kill $H; cat /tmp/run.txt; cat /tmp/host.txt; tail -3 /tmp/user.txt; pkill btmon; sleep 0.5
btmon -r /w/bt.snoop 2>/dev/null | grep -E -A9 "LE Connection Complete|Connection Update|Connection Parameter Update" | grep -E "Complete|Update|interval|timeout|Result" | head -40
