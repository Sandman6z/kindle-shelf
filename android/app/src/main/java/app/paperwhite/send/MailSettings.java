package app.paperwhite.send;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Date;
import java.util.Properties;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.mail.Message;
import javax.mail.Session;
import javax.mail.Transport;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeBodyPart;
import javax.mail.internet.MimeMessage;
import javax.mail.internet.MimeMultipart;

final class MailSettings {
    private static final String KEY_ALIAS = "smtp-password";
    final String host;
    final String sender;
    final String kindle;
    final String password;

    MailSettings(String host, String sender, String kindle, String password) {
        this.host = host;
        this.sender = sender;
        this.kindle = kindle;
        this.password = password;
    }

    private static SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(KEY_ALIAS)) return (SecretKey) store.getKey(KEY_ALIAS, null);
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }

    static boolean validKindle(String address) {
        return address.matches("(?i)[a-z0-9._%+-]+@kindle\\.com");
    }

    void save(SharedPreferences prefs) throws Exception {
        if (!host.matches("(?i)[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?") ||
            !sender.matches("[^\\s@<>(),;:]+@[^\\s@<>(),;:]+") ||
            !validKindle(kindle) || password.isEmpty()) {
            throw new IllegalArgumentException("请填写 SMTP 服务器、发件邮箱、授权码和 @kindle.com 地址。");
        }
        new InternetAddress(sender, true).validate();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        String secret = Base64.encodeToString(cipher.doFinal(password.getBytes(StandardCharsets.UTF_8)),
            Base64.NO_WRAP);
        prefs.edit().putString("host", host).putString("sender", sender).putString("kindle", kindle)
            .putString("secret", secret).putString("iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
            .apply();
    }

    static MailSettings read(SharedPreferences prefs) throws Exception {
        String secret = prefs.getString("secret", "");
        if (secret.isEmpty()) return null;
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        byte[] iv = Base64.decode(prefs.getString("iv", ""), Base64.NO_WRAP);
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
        String password = new String(cipher.doFinal(Base64.decode(secret, Base64.NO_WRAP)),
            StandardCharsets.UTF_8);
        return new MailSettings(prefs.getString("host", ""), prefs.getString("sender", ""),
            prefs.getString("kindle", ""), password);
    }

    void send(File book) throws Exception {
        send(book, kindle);
    }

    void send(File book, String recipient) throws Exception {
        Properties properties = new Properties();
        properties.setProperty("mail.smtp.auth", "true");
        properties.setProperty("mail.smtp.ssl.enable", "true");
        properties.setProperty("mail.smtp.ssl.checkserveridentity", "true");
        properties.setProperty("mail.smtp.connectiontimeout", "15000");
        properties.setProperty("mail.smtp.timeout", "30000");
        properties.setProperty("mail.smtp.writetimeout", "30000");
        properties.setProperty("mail.mime.encodefilename", "true");
        Session session = Session.getInstance(properties);
        MimeMessage message = new MimeMessage(session);
        message.setFrom(new InternetAddress(sender));
        message.setRecipient(Message.RecipientType.TO, new InternetAddress(recipient));
        message.setSubject("Kindle document", "UTF-8");
        message.setSentDate(new Date());

        MimeBodyPart text = new MimeBodyPart();
        text.setText("Sent from the Kindle transfer app.", "UTF-8");
        MimeBodyPart attachment = new MimeBodyPart();
        attachment.attachFile(book, BookProvider.mime(book), "base64");
        MimeMultipart parts = new MimeMultipart();
        parts.addBodyPart(text);
        parts.addBodyPart(attachment);
        message.setContent(parts);
        message.saveChanges();

        Transport transport = session.getTransport("smtp");
        try {
            transport.connect(host, 465, sender, password);
            transport.sendMessage(message, message.getAllRecipients());
        } finally {
            if (transport.isConnected()) {
                try { transport.close(); } catch (javax.mail.MessagingException ignored) {
                    // The server's DATA response determines whether submission was accepted.
                }
            }
        }
    }
}
