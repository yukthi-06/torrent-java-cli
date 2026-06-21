package org.torrent.creator;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/**
 * A standalone, self-contained Java CLI utility to create .torrent files.
 * Features:
 * - Hand-crafted, zero-dependency Bencode encoder.
 * - Single-file and multi-file recursive directory torrent creation.
 * - Auto-piece size selection based on data size.
 * - Command-line interface with custom output path, trackers, comments, and piece sizes.
 */
public class TorrentCreator {

    public static void main(String[] args) {
        if (args.length == 0 || hasHelpFlag(args)) {
            printUsage();
            return;
        }

        String inputPath = null;
        String trackerUrl = null;
        String outputPath = null;
        long pieceSize = -1; // -1 means auto-calculate
        String comment = null;
        String createdBy = "TorrentCreator";

        // Simple command line parsing
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg.startsWith("-i=") || arg.startsWith("--input=")) {
                inputPath = getArgValue(arg);
            } else if (arg.equals("-i") || arg.equals("--input")) {
                inputPath = getNextArg(args, ++i);
            } else if (arg.startsWith("-t=") || arg.startsWith("--tracker=")) {
                trackerUrl = getArgValue(arg);
            } else if (arg.equals("-t") || arg.equals("--tracker")) {
                trackerUrl = getNextArg(args, ++i);
            } else if (arg.startsWith("-o=") || arg.startsWith("--output=")) {
                outputPath = getArgValue(arg);
            } else if (arg.equals("-o") || arg.equals("--output")) {
                outputPath = getNextArg(args, ++i);
            } else if (arg.startsWith("-p=") || arg.startsWith("--piece-size=")) {
                pieceSize = Long.parseLong(getArgValue(arg));
            } else if (arg.equals("-p") || arg.equals("--piece-size")) {
                pieceSize = Long.parseLong(getNextArg(args, ++i));
            } else if (arg.startsWith("-c=") || arg.startsWith("--comment=")) {
                comment = getArgValue(arg);
            } else if (arg.equals("-c") || arg.equals("--comment")) {
                comment = getNextArg(args, ++i);
            } else if (arg.startsWith("-a=") || arg.startsWith("--creator=")) {
                createdBy = getArgValue(arg);
            } else if (arg.equals("-a") || arg.equals("--creator")) {
                createdBy = getNextArg(args, ++i);
            } else {
                // Positional arguments fallback if flag wasn't used
                if (inputPath == null) {
                    inputPath = arg;
                } else if (trackerUrl == null) {
                    trackerUrl = arg;
                } else if (outputPath == null) {
                    outputPath = arg;
                }
            }
        }

        if (inputPath == null) {
            System.err.println("Error: Input path is required.");
            printUsage();
            System.exit(1);
        }
        if (trackerUrl == null) {
            System.err.println("Error: Tracker URL is required.");
            printUsage();
            System.exit(1);
        }

        File inputFile = new File(inputPath);
        if (!inputFile.exists()) {
            System.err.println("Error: Input path does not exist: " + inputPath);
            System.exit(1);
        }

        if (outputPath == null) {
            outputPath = inputFile.getName() + ".torrent";
        }

        try {
            System.out.println("Analyzing input path: " + inputFile.getAbsolutePath());
            List<FileEntry> files = new ArrayList<>();
            long totalSize = scanFiles(inputFile, "", files);
            if (files.isEmpty()) {
                System.err.println("Error: No files found to torrent.");
                System.exit(1);
            }

            // Auto-calculate piece size if not specified
            if (pieceSize <= 0) {
                pieceSize = autoCalculatePieceSize(totalSize);
            }
            System.out.println("Total files: " + files.size());
            System.out.println("Total size: " + formatSize(totalSize));
            System.out.println("Piece size: " + formatSize(pieceSize) + " (" + pieceSize + " bytes)");

            System.out.println("Calculating piece hashes...");
            byte[] piecesHashes = calculatePiecesHashes(files, pieceSize);
            System.out.println("\nHashes calculated successfully.");

            System.out.println("Constructing torrent structure...");
            Map<String, Object> torrentMap = new LinkedHashMap<>();
            torrentMap.put("announce", trackerUrl);
            if (comment != null) {
                torrentMap.put("comment", comment);
            }
            torrentMap.put("created by", createdBy);
            torrentMap.put("creation date", System.currentTimeMillis() / 1000L);

            Map<String, Object> infoMap = new LinkedHashMap<>();
            infoMap.put("piece length", pieceSize);
            infoMap.put("pieces", piecesHashes);
            infoMap.put("name", inputFile.getName());

            if (inputFile.isFile()) {
                infoMap.put("length", totalSize);
            } else {
                // Multi-file torrent format
                List<Map<String, Object>> filesList = new ArrayList<>();
                for (FileEntry entry : files) {
                    Map<String, Object> fileMap = new LinkedHashMap<>();
                    fileMap.put("length", entry.length);
                    // Path is a list of subdirectories and filename
                    List<String> pathList = Arrays.asList(entry.relativePath.split("/"));
                    fileMap.put("path", pathList);
                    filesList.add(fileMap);
                }
                infoMap.put("files", filesList);
            }

            torrentMap.put("info", infoMap);

            System.out.println("Writing torrent to: " + outputPath);
            try (FileOutputStream fos = new FileOutputStream(outputPath)) {
                Bencode.encode(torrentMap, fos);
            }

            System.out.println("Torrent file created successfully!");

        } catch (Exception e) {
            System.err.println("Error creating torrent file: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }

    private static boolean hasHelpFlag(String[] args) {
        for (String arg : args) {
            if (arg.equals("-h") || arg.equals("--help")) {
                return true;
            }
        }
        return false;
    }

    private static String getArgValue(String arg) {
        int idx = arg.indexOf('=');
        return idx != -1 ? arg.substring(idx + 1) : "";
    }

    private static String getNextArg(String[] args, int index) {
        if (index < args.length) {
            return args[index];
        }
        System.err.println("Error: Missing value for argument.");
        System.exit(1);
        return "";
    }

    private static void printUsage() {
        System.out.println("Torrent Creator Utility");
        System.out.println("Usage:");
        System.out.println("  java org.torrent.cli.TorrentCreator [options]");
        System.out.println("Options:");
        System.out.println("  -i, --input=<path>         Path to file or folder to package (Required)");
        System.out.println("  -t, --tracker=<url>        Tracker announce URL (Required)");
        System.out.println("  -o, --output=<path>        Destination path for *.torrent file (Default: <input>.torrent)");
        System.out.println("  -p, --piece-size=<bytes>   Piece size in bytes (Auto-selected if not specified)");
        System.out.println("  -c, --comment=<comment>    Add a comment to the metadata");
        System.out.println("  -a, --creator=<name>       Name of creator program (Default: TorrentCreator)");
        System.out.println("  -h, --help                 Show this help message");
    }

    private static long scanFiles(File file, String relativePrefix, List<FileEntry> files) {
        if (file.isFile()) {
            String path = relativePrefix.isEmpty() ? file.getName() : relativePrefix + "/" + file.getName();
            files.add(new FileEntry(file, path, file.length()));
            return file.length();
        } else if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children == null) return 0;
            
            // Sort files alphabetically to ensure deterministic ordering
            Arrays.sort(children, Comparator.comparing(File::getName));
            long total = 0;
            for (File child : children) {
                String prefix = relativePrefix.isEmpty() ? "" : relativePrefix + "/";
                total += scanFiles(child, relativePrefix.isEmpty() ? file.getName() : relativePrefix + "/" + file.getName(), files);
            }
            return total;
        }
        return 0;
    }

    private static long autoCalculatePieceSize(long totalSize) {
        // Standard heuristic to select piece sizes between 16KB and 16MB
        if (totalSize < 5 * 1024 * 1024L) {          // < 5MB
            return 32 * 1024L;                       // 32 KB
        } else if (totalSize < 50 * 1024 * 1024L) {    // < 50MB
            return 64 * 1024L;                       // 64 KB
        } else if (totalSize < 150 * 1024 * 1024L) {   // < 150MB
            return 128 * 1024L;                      // 128 KB
        } else if (totalSize < 350 * 1024 * 1024L) {   // < 350MB
            return 256 * 1024L;                      // 256 KB
        } else if (totalSize < 1024 * 1024 * 1024L) {  // < 1GB
            return 512 * 1024L;                      // 512 KB
        } else if (totalSize < 2 * 1024 * 1024 * 1024L) { // < 2GB
            return 1024 * 1024L;                     // 1 MB
        } else if (totalSize < 4 * 1024 * 1024 * 1024L) { // < 4GB
            return 2048 * 1024L;                     // 2 MB
        } else if (totalSize < 8 * 1024 * 1024 * 1024L) { // < 8GB
            return 4096 * 1024L;                     // 4 MB
        } else if (totalSize < 16 * 1024 * 1024 * 1024L) { // < 16GB
            return 8192 * 1024L;                     // 8 MB
        } else {
            return 16384 * 1024L;                    // 16 MB
        }
    }

    private static byte[] calculatePiecesHashes(List<FileEntry> files, long pieceSize) throws IOException, NoSuchAlgorithmException {
        ByteArrayOutputStream hashesBuffer = new ByteArrayOutputStream();
        MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
        
        byte[] buffer = new byte[8192];
        long currentPieceBytesRead = 0;
        long totalBytesHashed = 0;
        long totalSize = 0;
        for (FileEntry f : files) totalSize += f.length;

        for (FileEntry entry : files) {
            try (InputStream is = new FileInputStream(entry.file)) {
                int bytesRead;
                while ((bytesRead = is.read(buffer)) != -1) {
                    int offset = 0;
                    while (offset < bytesRead) {
                        long remainingForPiece = pieceSize - currentPieceBytesRead;
                        int toWrite = (int) Math.min(bytesRead - offset, remainingForPiece);
                        
                        sha1.update(buffer, offset, toWrite);
                        offset += toWrite;
                        currentPieceBytesRead += toWrite;
                        totalBytesHashed += toWrite;

                        if (currentPieceBytesRead == pieceSize) {
                            hashesBuffer.write(sha1.digest());
                            currentPieceBytesRead = 0;
                        }
                    }
                    printProgress(totalBytesHashed, totalSize);
                }
            }
        }

        // Handle the last piece if it's less than pieceSize
        if (currentPieceBytesRead > 0) {
            hashesBuffer.write(sha1.digest());
        }

        // Print final newline for progress line
        System.out.println();
        return hashesBuffer.toByteArray();
    }

    private static void printProgress(long hashed, long total) {
        double percent = (double) hashed / total * 100;
        System.out.print(String.format("\rProgress: %.2f%% (%s / %s)", percent, formatSize(hashed), formatSize(total)));
        System.out.flush();
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        int exp = (int) (Math.log(bytes) / Math.log(1024));
        char pre = "KMGTPE".charAt(exp - 1);
        return String.format("%.1f %cB", bytes / Math.pow(1024, exp), pre);
    }

    private static class FileEntry {
        final File file;
        final String relativePath;
        final long length;

        FileEntry(File file, String relativePath, long length) {
            this.file = file;
            this.relativePath = relativePath.substring(relativePath.indexOf('/') + 1); // remove root directory prefix
            this.length = length;
        }
    }

    /**
     * Light Bencode encoder implementation.
     */
    public static class Bencode {
        public static void encode(Object o, OutputStream out) throws IOException {
            if (o instanceof String) {
                byte[] bytes = ((String) o).getBytes(StandardCharsets.UTF_8);
                out.write(String.valueOf(bytes.length).getBytes(StandardCharsets.US_ASCII));
                out.write(':');
                out.write(bytes);
            } else if (o instanceof byte[]) {
                byte[] bytes = (byte[]) o;
                out.write(String.valueOf(bytes.length).getBytes(StandardCharsets.US_ASCII));
                out.write(':');
                out.write(bytes);
            } else if (o instanceof Number) {
                out.write('i');
                out.write(String.valueOf(((Number) o).longValue()).getBytes(StandardCharsets.US_ASCII));
                out.write('e');
            } else if (o instanceof List) {
                out.write('l');
                for (Object item : (List<?>) o) {
                    encode(item, out);
                }
                out.write('e');
            } else if (o instanceof Map) {
                out.write('d');
                // Torrent files specify sorted keys lexicographically by key string
                @SuppressWarnings("unchecked")
                Map<String, Object> map = (Map<String, Object>) o;
                TreeMap<String, Object> sortedMap = new TreeMap<>(map);
                for (Map.Entry<String, Object> entry : sortedMap.entrySet()) {
                    encode(entry.getKey(), out);
                    encode(entry.getValue(), out);
                }
                out.write('e');
            } else {
                throw new IllegalArgumentException("Unsupported type for Bencoding: " + o.getClass().getName());
            }
        }
    }
}
