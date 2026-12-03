package app.paperwhite.send;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.zip.ZipFile;

final class BookFiles {
    static final int LIMIT = 20 * 1024 * 1024;

    static File save(File cache, String suggestedName, InputStream source) throws IOException {
        File folder = new File(new File(cache, "books"), UUID.randomUUID().toString());
        if (!folder.mkdirs()) throw new IOException("无法创建下载目录");
        File partial = new File(folder, "download");
        try {
            try (FileOutputStream output = new FileOutputStream(partial)) {
                byte[] buffer = new byte[32768];
                int total = 0;
                int count;
                while ((count = source.read(buffer)) != -1) {
                    total += count;
                    if (total > LIMIT) throw new IOException("本版本支持 20 MB 以内的文件");
                    output.write(buffer, 0, count);
                }
            }
            String type = identify(partial);
            String name = suggestedName == null ? "电子书" : suggestedName
                .replaceAll("[\\\\/\\p{Cntrl}]", "_").replaceFirst("(?i)\\.(epub|pdf)$", "").trim();
            if (name.isEmpty() || name.equals(".") || name.equals("..")) name = "电子书";
            int codePoints = Math.min(70, name.codePointCount(0, name.length()));
            name = name.substring(0, name.offsetByCodePoints(0, codePoints));
            File book = new File(folder, name + "." + type);
            if (!partial.renameTo(book)) throw new IOException("无法保存文件");
            return book;
        } finally {
            if (partial.exists()) partial.delete();
            folder.delete();
        }
    }

    private static String identify(File file) throws IOException {
        byte[] signature = new byte[5];
        try (InputStream input = new BufferedInputStream(new FileInputStream(file))) {
            int length = input.read(signature);
            if (length == 5 && "%PDF-".equals(new String(signature, StandardCharsets.US_ASCII))) {
                return "pdf";
            }
            if (length >= 4 && signature[0] == 'P' && signature[1] == 'K'
                && signature[2] == 3 && signature[3] == 4) {
                try (ZipFile zip = new ZipFile(file)) {
                    if (zip.getEntry("META-INF/container.xml") != null) return "epub";
                }
            }
        }
        throw new IOException("收到的内容不是 EPUB 或 PDF。若网站显示登录、验证或下载额度提示，请先在网页处理。");
    }

    static void prune(File cache, long cutoff) {
        File[] folders = new File(cache, "books").listFiles();
        if (folders == null) return;
        for (File folder : folders) {
            if (folder.lastModified() >= cutoff) continue;
            File[] files = folder.listFiles();
            if (files != null) for (File file : files) file.delete();
            folder.delete();
        }
    }
}
