package org.torrent.downloader;

import com.frostwire.jlibtorrent.AlertListener;
import com.frostwire.jlibtorrent.SessionManager;
import com.frostwire.jlibtorrent.Sha1Hash;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.TorrentStatus;
import com.frostwire.jlibtorrent.alerts.Alert;
import com.frostwire.jlibtorrent.alerts.AlertType;

import java.io.File;

/**
 * A Java program to download and seed torrents using the jlibtorrent library (v2.0+ compatible).
 */
public class TorrentDownloader {

    public static void main(String[] args) {
        if (args.length < 1) {
            System.out.println("Torrent Downloader & Seeder (jlibtorrent)");
            System.out.println("Usage:");
            System.out.println("  java -jar torrent-downloader.jar <torrent-file-path> [download-directory]");
            System.exit(1);
        }

        String torrentPath = args[0];
        String downloadDir = args.length > 1 ? args[1] : ".";

        File torrentFile = new File(torrentPath);
        if (!torrentFile.exists()) {
            System.err.println("Error: Torrent file not found at " + torrentPath);
            System.exit(1);
        }

        File saveDir = new File(downloadDir);
        if (!saveDir.exists()) {
            saveDir.mkdirs();
        }

        System.out.println("Initializing jlibtorrent session...");
        final SessionManager s = new SessionManager();
        s.start();

        // Listen for system/network alerts
        s.addListener(new AlertListener() {
            @Override
            public int[] types() {
                return null; // listen to all types
            }

            @Override
            public void alert(Alert<?> alert) {
                if (alert.type() == AlertType.PORTMAP_ERROR) {
                    System.err.println("\nPortmap Error: " + alert.message());
                }
            }
        });

        try {
            System.out.println("Loading torrent: " + torrentFile.getName());
            TorrentInfo ti = new TorrentInfo(torrentFile);
            s.download(ti, saveDir);

            // In jlibtorrent 2.x, look up the TorrentHandle by its Info-Hash
            Sha1Hash v1Hash = ti.infoHashV1();
            final TorrentHandle th = s.find(v1Hash);

            if (th == null) {
                System.err.println("Failed to initiate torrent download.");
                s.stop();
                System.exit(1);
            }

            System.out.println("Downloading to  : " + saveDir.getAbsolutePath());
            System.out.println("Press Ctrl+C to abort download or stop seeding.\n");

            // Download progress monitoring loop
            boolean reachedSeeding = false;
            while (!Thread.currentThread().isInterrupted()) {
                Thread.sleep(1000);

                if (!th.isValid()) {
                    continue;
                }

                TorrentStatus status = th.status();
                float progress = status.progress() * 100;
                
                System.out.print(String.format(
                        "\rProgress: %.2f%% | Down: %s/s | Up: %s/s | Peers: %d | State: %s    ",
                        progress,
                        formatRate(status.downloadRate()),
                        formatRate(status.uploadRate()),
                        status.numPeers(),
                        status.state().name()
                ));

                if (status.isSeeding() || status.state() == TorrentStatus.State.SEEDING) {
                    System.out.println("\nDownload complete! Continuing to seed...");
                    System.out.println("Press Ctrl+C to exit.");
                    reachedSeeding = true;
                    break;
                }
            }

            // Seeding monitor loop (runs indefinitely until interrupted by user)
            while (reachedSeeding && !Thread.currentThread().isInterrupted()) {
                Thread.sleep(1000);
                if (th.isValid()) {
                    TorrentStatus status = th.status();
                    System.out.print(String.format(
                            "\rSeeding | Up: %s/s | Peers: %d | Uploaded: %s   ",
                            formatRate(status.uploadRate()),
                            status.numPeers(),
                            formatSize(status.allTimeUpload())
                    ));
                }
            }

        } catch (InterruptedException e) {
            System.out.println("\nShutdown requested.");
        } catch (Exception e) {
            System.err.println("\nExecution Error: " + e.getMessage());
            e.printStackTrace();
        } finally {
            System.out.println("\nStopping jlibtorrent session...");
            s.stop();
            System.out.println("Session stopped.");
        }
    }

    private static String formatRate(long bytesPerSec) {
        if (bytesPerSec < 1024) return bytesPerSec + " B";
        int exp = (int) (Math.log(bytesPerSec) / Math.log(1024));
        char pre = "KMGTPE".charAt(exp - 1);
        return String.format("%.1f %cB", bytesPerSec / Math.pow(1024, exp), pre);
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        int exp = (int) (Math.log(bytes) / Math.log(1024));
        char pre = "KMGTPE".charAt(exp - 1);
        return String.format("%.1f %cB", bytes / Math.pow(1024, exp), pre);
    }
}
