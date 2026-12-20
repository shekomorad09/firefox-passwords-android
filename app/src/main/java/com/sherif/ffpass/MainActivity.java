package com.sherif.ffpass;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.util.Base64;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

// Local-only: no INTERNET permission. Reads logins.json + key4.db picked by
// the user, decrypts on-device with the optional Primary Password, and
// exports CSV/TXT to a location the user chooses.
public class MainActivity extends Activity {
    static final int PICK_LOGINS = 1, PICK_KEY = 2, SAVE_CSV = 3, SAVE_TXT = 4;
    Uri loginsUri, keyUri;
    EditText passBox;
    TextView status;
    List<String[]> rows;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = 40;
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("Firefox Passwords - local only, no internet");
        title.setTextSize(20);
        root.addView(title);

        root.addView(button("1) Choose logins.json", new View.OnClickListener() { public void onClick(View v) { pick(PICK_LOGINS); } }));
        root.addView(button("2) Choose key4.db", new View.OnClickListener() { public void onClick(View v) { pick(PICK_KEY); } }));

        TextView label = new TextView(this);
        label.setText("Primary Password (leave empty if not enabled):");
        root.addView(label);
        passBox = new EditText(this);
        passBox.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        root.addView(passBox);

        root.addView(button("3) Decrypt", new View.OnClickListener() { public void onClick(View v) { decrypt(); } }));
        root.addView(button("4) Save CSV (for Brave import)", new View.OnClickListener() { public void onClick(View v) { save(SAVE_CSV, "passwords.csv", "text/csv"); } }));
        root.addView(button("Save TXT (readable)", new View.OnClickListener() { public void onClick(View v) { save(SAVE_TXT, "passwords.txt", "text/plain"); } }));

        status = new TextView(this);
        status.setText("Pick the two files from your Firefox backup folder on this phone.");
        root.addView(status);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    Button button(String text, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(click);
        return b;
    }

    void pick(int code) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, code);
    }

    void save(int code, String name, String type) {
        if (rows == null || rows.isEmpty()) { toast("Decrypt first"); return; }
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(type);
        i.putExtra(Intent.EXTRA_TITLE, name);
        startActivityForResult(i, code);
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            if (code == PICK_LOGINS) { loginsUri = uri; status.setText("logins.json chosen. Now choose key4.db."); }
            else if (code == PICK_KEY) { keyUri = uri; status.setText("key4.db chosen. Press Decrypt."); }
            else if (code == SAVE_CSV) { write(uri, buildCsv()); status.setText("CSV saved (" + rows.size() + "). Import it, then delete it."); }
            else if (code == SAVE_TXT) { write(uri, buildTxt()); status.setText("TXT saved (" + rows.size() + "). Keep it private."); }
        } catch (Exception e) {
            status.setText("Error: " + e.getMessage());
        }
    }

    void decrypt() {
        try {
            if (loginsUri == null || keyUri == null) { toast("Choose both files first"); return; }
            File keyFile = copyToCache(keyUri, "key4.db");
            String json = new String(readAll(loginsUri), StandardCharsets.UTF_8);
            rows = Decryptor.decryptAll(keyFile, json, passBox.getText().toString());
            status.setText("Decrypted " + rows.size() + " logins. Now save CSV or TXT.");
        } catch (Exception e) {
            status.setText("Error: " + e.getMessage());
        }
    }

    byte[] readAll(Uri uri) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(uri);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    File copyToCache(Uri uri, String name) throws Exception {
        File f = new File(getCacheDir(), name);
        try (FileOutputStream out = new FileOutputStream(f)) { out.write(readAll(uri)); }
        return f;
    }

    void write(Uri uri, String text) throws Exception {
        try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    String csv(String s) { return "\"" + s.replace("\"", "\"\"") + "\""; }

    String buildCsv() {
        StringBuilder sb = new StringBuilder("name,url,username,password\n");
        for (String[] r : rows)
            sb.append(csv(r[0])).append(',').append(csv(r[0])).append(',')
              .append(csv(r[1])).append(',').append(csv(r[2])).append('\n');
        return sb.toString();
    }

    String buildTxt() {
        StringBuilder sb = new StringBuilder();
        for (String[] r : rows)
            sb.append("Site: ").append(r[0]).append("\nUsername: ").append(r[1])
              .append("\nPassword: ").append(r[2]).append("\n----------------------------------------\n");
        return sb.toString();
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    // ---------------- Decryption ----------------
    static class Decryptor {
        static List<String[]> decryptAll(File keyFile, String json, String master) throws Exception {
            SQLiteDatabase db = SQLiteDatabase.openDatabase(
                    keyFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY);
            byte[] globalSalt = null, item2 = null;
            List<byte[]> a11s = new ArrayList<>();
            try {
                try (Cursor c = db.rawQuery("SELECT item1, item2 FROM metadata WHERE id='password'", null)) {
                    if (c.moveToFirst()) { globalSalt = c.getBlob(0); item2 = c.getBlob(1); }
                }
                try (Cursor c = db.rawQuery("SELECT a11 FROM nssPrivate", null)) {
                    while (c.moveToNext()) if (!c.isNull(0)) a11s.add(c.getBlob(0));
                }
            } finally { db.close(); }
            if (globalSalt == null || item2 == null) throw new Exception("metadata not found in key4.db");
            String check = new String(decryptPbe(item2, globalSalt, master), StandardCharsets.UTF_8);
            if (!check.startsWith("password-check"))
                throw new Exception("Wrong Primary Password (or none was set but one was typed).");
            if (a11s.isEmpty()) throw new Exception("nssPrivate not found in key4.db");

            JSONArray logins = new JSONObject(json).getJSONArray("logins");
            Exception last = null;
            for (byte[] a11 : a11s) {
                try {
                    byte[] masterKey = decryptPbe(a11, globalSalt, master);
                    List<String[]> rows = new ArrayList<>();
                    for (int i = 0; i < logins.length(); i++) {
                        JSONObject login = logins.getJSONObject(i);
                        rows.add(new String[]{
                                login.getString("hostname"),
                                decryptField(login.getString("encryptedUsername"), masterKey),
                                decryptField(login.getString("encryptedPassword"), masterKey)});
                    }
                    return rows;
                } catch (Exception e) { last = e; }
            }
            throw last != null ? last : new Exception("Decryption failed");
        }

        static byte[] decryptPbe(byte[] der, byte[] globalSalt, String master) throws Exception {
            Node root = Node.parseAll(der);
            Node alg = root.children.get(0);
            String oid = Node.oid(alg.children.get(0).value);
            byte[] cipher = root.children.get(1).value;
            byte[] masterBytes = (master == null ? "" : master).getBytes(StandardCharsets.UTF_8);

            if (oid.equals("1.2.840.113549.1.12.5.1.3")) { // pbeWithSha1AndTripleDES-CBC
                byte[] entrySalt = alg.children.get(1).children.get(0).value;
                byte[] hp = sha("SHA-1", concat(globalSalt, masterBytes));
                byte[] pes = new byte[20];
                System.arraycopy(entrySalt, 0, pes, 0, Math.min(entrySalt.length, 20));
                byte[] chp = sha("SHA-1", concat(hp, entrySalt));
                byte[] k1 = hmacSha1(chp, concat(pes, entrySalt));
                byte[] tk = hmacSha1(chp, pes);
                byte[] k2 = hmacSha1(chp, concat(tk, entrySalt));
                byte[] k = concat(k1, k2);
                return crypt("DESede/CBC/NoPadding", "DESede",
                        Arrays.copyOfRange(k, 0, 24),
                        Arrays.copyOfRange(k, k.length - 8, k.length), cipher);
            }
            if (oid.equals("1.2.840.113549.1.5.13")) { // PBES2 / PBKDF2-HMAC-SHA256 / AES-256-CBC
                Node pbes2 = alg.children.get(1);
                Node params = pbes2.children.get(0).children.get(1);
                byte[] entrySalt = params.children.get(0).value;
                int iterations = (int) Node.intVal(params.children.get(1).value);
                int keyLength = (int) Node.intVal(params.children.get(2).value);
                byte[] ivRaw = pbes2.children.get(1).children.get(1).value;
                byte[] iv = ivRaw.length == 14 ? concat(new byte[]{0x04, 0x0E}, ivRaw) : ivRaw;
                byte[] passwordHash = sha("SHA-256", concat(globalSalt, masterBytes));
                // PBKDF2 with the raw hash bytes as password: use char[] trick via PBEKeySpec
                // is lossy, so implement PBKDF2-HMAC-SHA256 manually.
                byte[] key = pbkdf2Sha256(passwordHash, entrySalt, iterations, keyLength);
                return crypt("AES/CBC/NoPadding", "AES", key, iv, cipher);
            }
            throw new Exception("Unsupported encryption algorithm: " + oid);
        }

        static String decryptField(String base64, byte[] masterKey) throws Exception {
            Node root = Node.parseAll(Base64.decode(base64, Base64.DEFAULT));
            String oid = Node.oid(root.children.get(0).children.get(0).value);
            byte[] iv = root.children.get(0).children.get(1).value;
            byte[] cipher = root.children.get(1).value;
            byte[] plain;
            if (oid.equals("1.2.840.113549.3.7"))
                plain = crypt("DESede/CBC/NoPadding", "DESede", Arrays.copyOfRange(masterKey, 0, 24), iv, cipher);
            else if (oid.equals("2.16.840.1.101.3.4.1.42"))
                plain = crypt("AES/CBC/NoPadding", "AES", Arrays.copyOfRange(masterKey, 0, 32), iv, cipher);
            else throw new Exception("Unsupported login encryption: " + oid);
            int pad = plain[plain.length - 1] & 0xFF;
            if (pad < 1 || pad > 16 || pad > plain.length)
                throw new Exception("Bad padding (wrong Primary Password?)");
            return new String(plain, 0, plain.length - pad, StandardCharsets.UTF_8);
        }

        static byte[] crypt(String transformation, String keyAlg, byte[] key, byte[] iv, byte[] data) throws Exception {
            Cipher c = Cipher.getInstance(transformation);
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, keyAlg), new IvParameterSpec(iv));
            return c.doFinal(data);
        }

        static byte[] sha(String alg, byte[] data) throws Exception {
            return MessageDigest.getInstance(alg).digest(data);
        }

        static byte[] hmacSha1(byte[] key, byte[] data) throws Exception {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            return mac.doFinal(data);
        }

        static byte[] pbkdf2Sha256(byte[] password, byte[] salt, int iterations, int keyLength) throws Exception {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(password, "HmacSHA256"));
            byte[] result = new byte[keyLength];
            int blocks = (keyLength + 31) / 32;
            for (int block = 1; block <= blocks; block++) {
                mac.reset();
                mac.update(salt);
                byte[] u = mac.doFinal(new byte[]{(byte) (block >>> 24), (byte) (block >>> 16),
                        (byte) (block >>> 8), (byte) block});
                byte[] t = u.clone();
                for (int i = 1; i < iterations; i++) {
                    mac.reset();
                    u = mac.doFinal(u);
                    for (int j = 0; j < t.length; j++) t[j] ^= u[j];
                }
                System.arraycopy(t, 0, result, (block - 1) * 32,
                        Math.min(32, keyLength - (block - 1) * 32));
            }
            return result;
        }

        static byte[] concat(byte[]... parts) {
            int total = 0;
            for (byte[] p : parts) total += p.length;
            byte[] r = new byte[total];
            int o = 0;
            for (byte[] p : parts) { System.arraycopy(p, 0, r, o, p.length); o += p.length; }
            return r;
        }
    }

    // Minimal ASN.1 DER parser
    static class Node {
        int tag;
        byte[] value;
        List<Node> children = new ArrayList<>();

        static Node parseAll(byte[] data) { int[] pos = {0}; return parse(data, pos); }

        static Node parse(byte[] data, int[] pos) {
            Node n = new Node();
            n.tag = data[pos[0]++] & 0xFF;
            int len = data[pos[0]++] & 0xFF;
            if ((len & 0x80) != 0) {
                int num = len & 0x7F; len = 0;
                for (int i = 0; i < num; i++) len = (len << 8) | (data[pos[0]++] & 0xFF);
            }
            if (n.tag == 0x30 || n.tag == 0x31) {
                int end = pos[0] + len;
                while (pos[0] < end) n.children.add(parse(data, pos));
            } else {
                n.value = Arrays.copyOfRange(data, pos[0], pos[0] + len);
                pos[0] += len;
            }
            return n;
        }

        static String oid(byte[] v) {
            StringBuilder sb = new StringBuilder();
            sb.append((v[0] & 0xFF) / 40).append('.').append((v[0] & 0xFF) % 40);
            long cur = 0;
            for (int i = 1; i < v.length; i++) {
                cur = (cur << 7) | (v[i] & 0x7F);
                if ((v[i] & 0x80) == 0) { sb.append('.').append(cur); cur = 0; }
            }
            return sb.toString();
        }

        static long intVal(byte[] v) {
            long r = 0;
            for (byte b : v) r = (r << 8) | (b & 0xFF);
            return r;
        }
    }
}
