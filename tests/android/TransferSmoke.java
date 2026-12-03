package app.paperwhite.send;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import javax.mail.*;
import javax.mail.internet.*;
import javax.net.ssl.*;

public class TransferSmoke {
    public static void main(String[] args) throws Exception {
        if (!SiteAddress.DEFAULT.equals(SiteAddress.normalize(" z-lib.sk "))
            || !"https://books.example.org/catalog".equals(SiteAddress.normalize("books.example.org/catalog"))
            || !MailSettings.validKindle("updated@kindle.com")
            || MailSettings.validKindle("updated@kindle.com.example")) {
            throw new AssertionError("Maintenance validation");
        }
        for (String invalid : new String[] {"http://z-lib.sk", "https://login@z-lib.sk",
            "https://z-lib.sk/?secret=value", "https://z-lib.sk:70000", " "}) {
            try {
                SiteAddress.normalize(invalid);
                throw new AssertionError("Invalid site accepted");
            } catch (IllegalArgumentException expected) {
                // Expected.
            }
        }
        File cache = Files.createTempDirectory("kindle-transfer-smoke").toFile();
        byte[] pdf = "%PDF-1.7\n% test fixture".getBytes(StandardCharsets.US_ASCII);
        File book = BookFiles.save(cache, "中文样书.PDF", new ByteArrayInputStream(pdf));
        if (!book.getName().equals("中文样书.pdf")) throw new AssertionError(book.getName());
        try {
            BookFiles.save(cache, "login.epub",
                new ByteArrayInputStream("<html>Sign in</html>".getBytes(StandardCharsets.UTF_8)));
            throw new AssertionError("HTML accepted");
        } catch (IOException expected) {
            if (!expected.getMessage().contains("EPUB")) throw expected;
        }

        ByteArrayOutputStream epub = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(epub)) {
            zip.putNextEntry(new ZipEntry("mimetype"));
            zip.write("application/epub+zip".getBytes(StandardCharsets.US_ASCII));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("META-INF/container.xml"));
            zip.write("<container/>".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        if (!BookFiles.save(cache, "sample", new ByteArrayInputStream(epub.toByteArray()))
            .getName().equals("sample.epub")) throw new AssertionError("EPUB type");
        ByteArrayOutputStream wrongZip = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(wrongZip)) {
            zip.putNextEntry(new ZipEntry("META-INF/container.xml"));
            zip.write("<container/>".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        try {
            BookFiles.save(cache, "not-a-book.epub", new ByteArrayInputStream(wrongZip.toByteArray()));
            throw new AssertionError("An ordinary ZIP was accepted as EPUB");
        } catch (IOException expected) {
            if (!expected.getMessage().contains("EPUB")) throw expected;
        }

        try (SSLServerSocket server = (SSLServerSocket) SSLServerSocketFactory.getDefault()
            .createServerSocket(465, 1, InetAddress.getLoopbackAddress())) {
            server.setSoTimeout(10000);
            ExecutorService executor = Executors.newSingleThreadExecutor();
            Future<byte[]> submitted = executor.submit(() -> receive(server));
            try {
                new MailSettings("localhost", "reader@example.test", "previous@kindle.com", "test-secret").send(book, "device@kindle.com");
                MimeMessage mail = new MimeMessage(Session.getInstance(new Properties()),
                    new ByteArrayInputStream(submitted.get(10, TimeUnit.SECONDS)));
                MimeMultipart parts = (MimeMultipart) mail.getContent();
                BodyPart attachment = parts.getBodyPart(1);
                if (!"device@kindle.com".equals(mail.getAllRecipients()[0].toString())
                    || !"中文样书.pdf".equals(attachment.getFileName())
                    || !attachment.isMimeType("application/pdf")
                    || !Arrays.equals(attachment.getInputStream().readAllBytes(), pdf)) {
                    throw new AssertionError("Unexpected MIME attachment");
                }
            } finally {
                executor.shutdownNow();
            }
        }
        System.out.println("PASS maintenance validation, PDF, EPUB, HTML rejection, TLS SMTP auth and attachment");
    }

    private static byte[] receive(SSLServerSocket server) throws Exception {
        try (Socket client = server.accept()) {
            client.setSoTimeout(10000);
            BufferedReader input = new BufferedReader(new InputStreamReader(client.getInputStream(),
                StandardCharsets.US_ASCII));
            BufferedWriter output = new BufferedWriter(new OutputStreamWriter(client.getOutputStream(),
                StandardCharsets.US_ASCII));
            reply(output, "220 localhost ESMTP");
            ByteArrayOutputStream mail = new ByteArrayOutputStream();
            boolean authenticated = false;
            String line;
            while ((line = input.readLine()) != null) {
                if (line.startsWith("EHLO ")) {
                    reply(output, "250-localhost\r\n250 AUTH PLAIN");
                } else if (line.startsWith("AUTH PLAIN ")) {
                    String auth = new String(Base64.getDecoder().decode(line.substring(11)), StandardCharsets.UTF_8);
                    String[] fields = auth.split("\0", -1);
                    if (fields.length != 3 || !fields[1].equals("reader@example.test")
                        || !fields[2].equals("test-secret")) throw new AssertionError("SMTP auth");
                    authenticated = true;
                    reply(output, "235 Authenticated");
                } else if (line.equals("DATA")) {
                    if (!authenticated) throw new AssertionError("SMTP missing auth");
                    reply(output, "354 Send message");
                    while ((line = input.readLine()) != null && !line.equals(".")) {
                        mail.write((line + "\r\n").getBytes(StandardCharsets.US_ASCII));
                    }
                    reply(output, "250 accepted");
                } else if (line.equals("QUIT")) {
                    reply(output, "221 Bye");
                    return mail.toByteArray();
                } else {
                    reply(output, "250 OK");
                }
            }
            return mail.toByteArray();
        }
    }

    private static void reply(BufferedWriter output, String value) throws IOException {
        output.write(value + "\r\n");
        output.flush();
    }
}
