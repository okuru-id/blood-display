import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;

/** Dijalankan di emulator lewat app_process: berperan sebagai app lain, atau mengirim satu datagram. */
public class Tamu {
    public static void main(String[] a) throws Exception {
        if (a[0].equals("udp")) {
            byte[] d = new byte[a[2].length() / 2];
            for (int i = 0; i < d.length; i++) d[i] = (byte) Integer.parseInt(a[2].substring(2 * i, 2 * i + 2), 16);
            new DatagramSocket().send(new DatagramPacket(d, d.length, InetAddress.getByName("127.0.0.1"), Integer.parseInt(a[1])));
            return;
        }
        LocalSocket s = new LocalSocket();
        s.connect(new LocalSocketAddress(a[1]));
        s.setSoTimeout(3000);
        int n;
        try {
            n = s.getInputStream().read(new byte[4096]);
        } catch (Exception e) {
            n = -2;
        }
        System.out.println("uid " + android.os.Process.myUid() + " dapat " + n);
    }
}
