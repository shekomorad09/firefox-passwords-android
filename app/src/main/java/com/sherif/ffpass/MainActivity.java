package com.sherif.ffpass;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.view.WindowManager;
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
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import android.provider.DocumentsContract;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

// Local-only: no INTERNET permission. Reads logins.json + key4.db picked by
// the user, decrypts on-device with the optional Primary Password, and
// exports CSV/TXT to a location the user chooses.
//
// UI: Microsoft Fluent 2 design language implemented with platform views —
// Fluent color tokens (brand #0F6CBD), 4/8dp corner radii, layered acrylic-
// like header surface, elevation cards with 1dp neutral strokes, Segoe-style
// type ramp (28/20/14/12), 4dp spacing grid, light + dark token sets.
public class MainActivity extends Activity {
    static final int PICK_LOGINS = 1, PICK_KEY = 2, SAVE_CSV = 3, SAVE_TXT = 4,
            PICK_COOKIES = 5, PICK_SESSION = 6, SAVE_COOKIES = 7, SAVE_LINKS = 8, SAVE_COOKIES_JSON = 9, SAVE_COOKIES_PER_SITE = 10;
    Uri loginsUri, keyUri;
    EditText passBox;
    TextView status, loginsState, keyState, resultsTitle;
    TextView badge1, badge2, badge3;
    LinearLayout resultsCard, resultsList;
    List<String[]> rows;
    List<String[]> cookieRows; // host,name,value,path,expiry,secure,httpOnly
    List<String> sessionUrls;
    TextView cookiesState, sessionState, cookiesTitle;
    LinearLayout cookiesCard, cookiesList;
    boolean dark, passVisible;

    // Fluent 2 tokens (light / dark)
    int bg, card, stroke, text1, text2, fieldBg;
    static final int BRAND = 0xFF0F6CBD, BRAND_HOVER = 0xFF115EA3,
            BRAND_PRESSED = 0xFF0C3B5E, BRAND_TINT = 0xFFEBF3FC,
            SUCCESS = 0xFF107C10, DANGER = 0xFFC50F1F;

    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE);
        dark = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        bg      = dark ? 0xFF292929 : 0xFFF5F5F5;  // neutralBackground2 / 1
        card    = dark ? 0xFF333333 : 0xFFFFFFFF;  // neutralBackground1
        stroke  = dark ? 0xFF484848 : 0xFFE0E0E0;  // neutralStroke1
        text1   = dark ? 0xFFFFFFFF : 0xFF242424;  // neutralForeground1
        text2   = dark ? 0xFFD6D6D6 : 0xFF616161;  // neutralForeground2
        fieldBg = dark ? 0xFF292929 : 0xFFFFFFFF;

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        scroll.addView(root);
        setContentView(scroll);

        root.addView(header());

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(16), dp(16), dp(32));
        root.addView(body);

        // ---- Card 1: pick files ----
        LinearLayout c1 = card();
        c1.addView(cardTitle("١  •  اختيار ملفات النسخة الاحتياطية"));
        badge1 = badge("1");
        loginsState = caption("لم يُختَر بعد");
        c1.addView(fileRow(badge1, "logins.json", "ملف تسجيلات الدخول المشفرة", loginsState,
                new View.OnClickListener() { public void onClick(View v) { pick(PICK_LOGINS); } }));
        c1.addView(divider());
        badge2 = badge("2");
        keyState = caption("لم يُختَر بعد");
        c1.addView(fileRow(badge2, "key4.db", "قاعدة بيانات المفتاح الرئيسي", keyState,
                new View.OnClickListener() { public void onClick(View v) { pick(PICK_KEY); } }));
        body.addView(c1);

        // ---- Card 2: primary password + decrypt ----
        LinearLayout c2 = card();
        c2.addView(cardTitle("٢  •  كلمة السر الرئيسية وفك التشفير"));
        TextView label = bodyText("كلمة السر الرئيسية (اتركها فارغة إن لم تكن مفعّلة)");
        c2.addView(label);
        LinearLayout passRow = new LinearLayout(this);
        passRow.setOrientation(LinearLayout.HORIZONTAL);
        passRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        pp.setMarginEnd(dp(8));
        passBox = new EditText(this);
        passBox.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passBox.setHint("Primary Password");
        passBox.setTextSize(14);
        passBox.setTextColor(text1);
        passBox.setHintTextColor(text2);
        passBox.setPadding(dp(12), 0, dp(12), 0);
        passBox.setBackground(fieldBackground());
        passBox.setLayoutParams(pp);
        passRow.addView(passBox);
        final Button eye = secondaryButton("إظهار");
        eye.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                passVisible = !passVisible;
                passBox.setInputType(InputType.TYPE_CLASS_TEXT | (passVisible
                        ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                        : InputType.TYPE_TEXT_VARIATION_PASSWORD));
                passBox.setSelection(passBox.getText().length());
                eye.setText(passVisible ? "إخفاء" : "إظهار");
            }
        });
        passRow.addView(eye);
        LinearLayout.LayoutParams prp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        prp.topMargin = dp(8);
        passRow.setLayoutParams(prp);
        c2.addView(passRow);

        Button decryptBtn = primaryButton("🔓  فك التشفير");
        LinearLayout.LayoutParams dbp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        dbp.topMargin = dp(16);
        decryptBtn.setLayoutParams(dbp);
        decryptBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { decrypt(); }
        });
        badge3 = badge("3");
        LinearLayout decRow = new LinearLayout(this);
        decRow.setOrientation(LinearLayout.HORIZONTAL);
        decRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams brp = new LinearLayout.LayoutParams(dp(28), dp(28));
        brp.setMarginEnd(dp(12));
        badge3.setLayoutParams(brp);
        decRow.addView(badge3);
        LinearLayout.LayoutParams drp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        decryptBtn.setLayoutParams(drp);
        decRow.addView(decryptBtn);
        LinearLayout.LayoutParams drowp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        drowp.topMargin = dp(16);
        decRow.setLayoutParams(drowp);
        c2.addView(decRow);
        body.addView(c2);

        // ---- InfoBar status ----
        body.addView(infoBar());

        // ---- Results card (hidden until decrypted) ----
        resultsCard = card();
        resultsTitle = cardTitle("النتيجة");
        resultsCard.addView(resultsTitle);
        resultsList = new LinearLayout(this);
        resultsList.setOrientation(LinearLayout.VERTICAL);
        resultsCard.addView(resultsList);
        resultsCard.setVisibility(View.GONE);
        body.addView(resultsCard);

        // ---- Card 3: export ----
        LinearLayout c3 = card();
        c3.addView(cardTitle("٣  •  التصدير"));
        Button csv = primaryButton("حفظ CSV  —  للاستيراد في Brave");
        csv.setLayoutParams(fullBtn());
        csv.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { save(SAVE_CSV, "passwords.csv", "text/csv"); }
        });
        c3.addView(csv);
        Button txt = secondaryButton("حفظ TXT  —  نسخة مقروءة");
        LinearLayout.LayoutParams tp = fullBtn(); tp.topMargin = dp(8);
        txt.setLayoutParams(tp);
        txt.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { save(SAVE_TXT, "passwords.txt", "text/plain"); }
        });
        c3.addView(txt);
        TextView warn = caption("⚠  الملف المُصدَّر يحتوي كلمات سر مكشوفة: استورده ثم احذفه فوراً، ولا تشاركه مع أحد.");
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        wp.topMargin = dp(12);
        warn.setLayoutParams(wp);
        c3.addView(warn);
        body.addView(c3);

        body.addView(cookiesCard());

        TextView foot = caption("Fluent UI  •  يعمل بالكامل على الجهاز  •  لا صلاحية إنترنت في التطبيق");
        foot.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fp.topMargin = dp(8);
        foot.setLayoutParams(fp);
        body.addView(foot);
    }

    // ---------- Fluent building blocks ----------

    View header() {
        // Acrylic-like layered surface: brand gradient + translucent sheen.
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.VERTICAL);
        h.setPadding(dp(20), dp(36), dp(20), dp(24));
        GradientDrawable base = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF0C3B5E, BRAND, 0xFF2B88D8});
        GradientDrawable sheen = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x33FFFFFF, 0x00FFFFFF});
        h.setBackground(new LayerDrawable(new GradientDrawable[]{base, sheen}));

        TextView icon = new TextView(this);
        icon.setText("🔑");
        icon.setTextSize(30);
        h.addView(icon);

        TextView title = new TextView(this);
        title.setText("كلمات سر فايرفوكس");
        title.setTextSize(28);                       // Fluent Title ramp
        title.setTextColor(Color.WHITE);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams tip = wrap(); tip.topMargin = dp(8);
        title.setLayoutParams(tip);
        h.addView(title);

        TextView sub = new TextView(this);
        sub.setText("فك تشفير نسخة Firefox الاحتياطية على جهازك وتصديرها إلى Brave");
        sub.setTextSize(14);
        sub.setTextColor(0xE6FFFFFF);
        LinearLayout.LayoutParams sp = wrap(); sp.topMargin = dp(4);
        sub.setLayoutParams(sp);
        h.addView(sub);

        TextView pill = new TextView(this);
        pill.setText("🛡  محلي ١٠٠٪  •  بدون إنترنت  •  بدون حسابات");
        pill.setTextSize(12);
        pill.setTextColor(Color.WHITE);
        pill.setPadding(dp(12), dp(6), dp(12), dp(6));
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(0x33FFFFFF);
        pillBg.setCornerRadius(dp(999));
        pillBg.setStroke(dp(1), 0x66FFFFFF);
        pill.setBackground(pillBg);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        plp.topMargin = dp(16);
        pill.setLayoutParams(plp);
        h.addView(pill);
        return h;
    }

    LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        GradientDrawable bgd = new GradientDrawable();
        bgd.setColor(card);
        bgd.setCornerRadius(dp(8));                  // Fluent card radius
        bgd.setStroke(dp(1), stroke);
        c.setBackground(bgd);
        c.setElevation(dp(2));                       // Fluent shadow 4-ish
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.bottomMargin = dp(16);
        c.setLayoutParams(p);
        return c;
    }

    TextView cardTitle(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(20);                           // Fluent Subtitle ramp
        t.setTextColor(text1);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams p = wrap(); p.bottomMargin = dp(12);
        t.setLayoutParams(p);
        return t;
    }

    TextView bodyText(String s) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(14); t.setTextColor(text1);
        return t;
    }

    TextView caption(String s) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(12); t.setTextColor(text2);
        return t;
    }

    TextView badge(String n) {
        TextView b = new TextView(this);
        b.setText(n);
        b.setTextSize(14);
        b.setTextColor(Color.WHITE);
        b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(BRAND);
        b.setBackground(d);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(28), dp(28)));
        return b;
    }

    void badgeDone(TextView b) {
        b.setText("✓");
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(SUCCESS);
        b.setBackground(d);
    }

    View divider() {
        View v = new View(this);
        v.setBackgroundColor(stroke);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        p.topMargin = dp(12); p.bottomMargin = dp(12);
        v.setLayoutParams(p);
        return v;
    }

    View fileRow(TextView badge, String name, String desc, TextView state,
                 View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(28), dp(28));
        bp.setMarginEnd(dp(12));
        badge.setLayoutParams(bp);
        row.addView(badge);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView n = bodyText(name);
        n.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        texts.addView(n);
        texts.addView(caption(desc));
        texts.addView(state);
        row.addView(texts, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button pick = secondaryButton("اختيار…");
        pick.setOnClickListener(click);
        row.addView(pick);
        return row;
    }

    GradientDrawable rounded(int fill, int strokeColor, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) d.setStroke(dp(1), strokeColor);
        return d;
    }

    Button primaryButton(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(14);
        b.setTextColor(Color.WHITE);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setAllCaps(false);
        StateListDrawable bgd = new StateListDrawable();
        bgd.addState(new int[]{android.R.attr.state_pressed}, rounded(BRAND_PRESSED, 0, 4));
        bgd.addState(new int[]{}, rounded(BRAND, 0, 4));
        b.setBackground(bgd);
        b.setStateListAnimator(null);
        return b;
    }

    Button secondaryButton(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(14);
        b.setTextColor(text1);
        b.setAllCaps(false);
        StateListDrawable bgd = new StateListDrawable();
        bgd.addState(new int[]{android.R.attr.state_pressed},
                rounded(dark ? 0xFF3D3D3D : 0xFFF0F0F0, stroke, 4));
        bgd.addState(new int[]{}, rounded(card, stroke, 4));
        b.setBackground(bgd);
        b.setStateListAnimator(null);
        b.setMinHeight(dp(40));
        return b;
    }

    LayerDrawable fieldBackground() {
        // Fluent text field: neutral stroke + 2dp brand underline.
        GradientDrawable box = rounded(fieldBg, dark ? 0xFF6E6E6E : 0xFFD1D1D1, 4);
        GradientDrawable line = new GradientDrawable();
        line.setColor(BRAND);
        LayerDrawable layers = new LayerDrawable(new GradientDrawable[]{box, line});
        layers.setLayerInset(1, dp(8), dp(38), dp(8), 0);
        return layers;
    }


    LinearLayout cookiesCard() {
        LinearLayout c = card();
        c.addView(cardTitle("٤  •  الكوكيز والجلسات والروابط"));
        TextView warn = caption("⚠  الكوكيز تعادل تسجيل دخولك: لا تشاركها ولا ترفعها لأي موقع. "
                + "الروابط وحدها لا تفتح حسابك؛ لازم تستورد cookies.txt في متصفح يدعم الاستيراد أولاً، "
                + "وصلاحية الجلسة يقررها الموقع نفسه وقد تكون منتهية أو ملغاة.");
        c.addView(warn);
        cookiesState = caption("لم يُختَر بعد");
        c.addView(fileRow(badge("🍪"), "cookies.sqlite", "كوكيز Firefox من النسخة الاحتياطية", cookiesState,
                new View.OnClickListener() { public void onClick(View v) { pick(PICK_COOKIES); } }));
        c.addView(divider());
        sessionState = caption("لم يُختَر بعد");
        c.addView(fileRow(badge("🗂"), "sessionstore.jsonlz4", "تبويبات وجلسة Firefox المحفوظة (اختياري)", sessionState,
                new View.OnClickListener() { public void onClick(View v) { pick(PICK_SESSION); } }));
        Button exp = primaryButton("حفظ cookies.txt  —  Netscape للاستيراد في المتصفح");
        exp.setLayoutParams(fullBtn());
        exp.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { saveCookies(); } });
        c.addView(exp);
        Button expJson = secondaryButton("حفظ cookies.json  —  صيغة Brave / EditThisCookie / Cookie-Editor");
        LinearLayout.LayoutParams lpj = fullBtn(); lpj.topMargin = dp(8);
        expJson.setLayoutParams(lpj);
        expJson.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { saveCookiesJson(); } });
        c.addView(expJson);
        Button expPerSite = secondaryButton("حفظ JSON منفصل لكل موقع  —  اختر مجلداً (الأكثر أماناً)");
        LinearLayout.LayoutParams lpp = fullBtn(); lpp.topMargin = dp(8);
        expPerSite.setLayoutParams(lpp);
        expPerSite.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { saveCookiesPerSite(); } });
        c.addView(expPerSite);
        TextView how = caption("طريقة الاستيراد الآمنة في Brave:\n"
                + "١) Brave لا يستورد الكوكيز مباشرة؛ تحتاج إضافة استيراد، والإضافة ترى كل كوكيزك فهي خطر حقيقي.\n"
                + "٢) استخدم فقط إضافة مفتوحة المصدر معروفة وموثقة (مثل Cookie-Editor) من متجر Chrome الرسمي، وراجع صلاحياتها، ولا تثبت أي إضافة عشوائية.\n"
                + "٣) الأفضل: استخدم «JSON منفصل لكل موقع»، افتح الموقع، استورد ملفه الصغير فقط من الإضافة، حدّث الصفحة، وكرر. لا تلصق cookies.json الكامل.\n"
                + "٤) بعد الانتهاء: احذف cookies.json وcookies.txt من الهاتف والكمبيوتر وسلة المحذوفات، وفكّر في حذف الإضافة نفسها.\n"
                + "٥) الجلسة قد تكون منتهية أو ملغاة من الموقع، فلا ضمان لفتح الحساب.");
        c.addView(how);
        Button links = secondaryButton("حفظ links.txt  —  روابط المواقع والتبويبات");
        LinearLayout.LayoutParams lp = fullBtn(); lp.topMargin = dp(8);
        links.setLayoutParams(lp);
        links.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { saveLinks(); } });
        c.addView(links);
        cookiesTitle = cardTitle("المواقع والانتهاء");
        cookiesList = new LinearLayout(this);
        cookiesList.setOrientation(LinearLayout.VERTICAL);
        cookiesCard = c;
        c.addView(cookiesTitle);
        c.addView(cookiesList);
        cookiesTitle.setVisibility(View.GONE);
        return c;
    }

    void saveCookies() {
        if (cookieRows == null || cookieRows.isEmpty()) { toast("اختر cookies.sqlite أولاً"); return; }
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TITLE, "cookies.txt");
        startActivityForResult(i, SAVE_COOKIES);
    }
    void saveCookiesJson() {
        if (cookieRows == null || cookieRows.isEmpty()) { toast("اختر cookies.sqlite أولاً"); return; }
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("application/json");
        i.putExtra(Intent.EXTRA_TITLE, "cookies.json");
        startActivityForResult(i, SAVE_COOKIES_JSON);
    }
    void saveCookiesPerSite() {
        if (cookieRows == null || cookieRows.isEmpty()) { toast("اختر cookies.sqlite أولاً"); return; }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        startActivityForResult(i, SAVE_COOKIES_PER_SITE);
    }
    void saveLinks() {
        if ((cookieRows == null || cookieRows.isEmpty())
                && (sessionUrls == null || sessionUrls.isEmpty())) {
            toast("اختر cookies.sqlite أو sessionstore.jsonlz4 أولاً"); return; }
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TITLE, "links.txt");
        startActivityForResult(i, SAVE_LINKS);
    }

    void importCookies(Uri uri) throws Exception {
        File f = copyToCache(uri, "cookies.sqlite");
        try {
            cookieRows = new ArrayList<>();
            SQLiteDatabase db = SQLiteDatabase.openDatabase(
                    f.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY);
            try (Cursor cur = db.rawQuery(
                    "SELECT host,name,value,path,expiry,isSecure,isHttpOnly FROM moz_cookies ORDER BY host,name", null)) {
                while (cur.moveToNext()) cookieRows.add(new String[]{
                        nz(cur.getString(0)), nz(cur.getString(1)), nz(cur.getString(2)),
                        nz(cur.getString(3)).isEmpty() ? "/" : cur.getString(3),
                        String.valueOf(cur.getLong(4)),
                        String.valueOf(cur.getInt(5)), String.valueOf(cur.getInt(6))});
            } finally { db.close(); }
        } finally { secureDelete(f); }
        cookiesState.setText("✓ " + cookieRows.size() + " كوكي");
        cookiesState.setTextColor(SUCCESS);
        showCookies();
        status.setText("تم استيراد " + cookieRows.size() + " كوكي محلياً. صدّر cookies.json لـBrave أو cookies.txt ثم links.txt.");
    }

    void importSession(Uri uri) throws Exception {
        byte[] raw = readAll(uri);
        String json = new String(MozLz4.decompress(raw), StandardCharsets.UTF_8);
        sessionUrls = new ArrayList<>();
        collectUrls(new JSONObject(json), sessionUrls);
        sessionUrls = new ArrayList<>(new LinkedHashSet<>(sessionUrls));
        sessionState.setText("✓ " + sessionUrls.size() + " رابط تبويب");
        sessionState.setTextColor(SUCCESS);
        showCookies();
        status.setText("تمت قراءة الجلسة: " + sessionUrls.size() + " رابط. صلاحية الدخول يقررها كل موقع.");
    }

    // Collect tab entry URLs from sessionstore (windows/tabs/entries, closed tabs).
    void collectUrls(Object o, List<String> out) throws Exception {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            JSONArray names = j.names();
            if (names == null) return;
            for (int i = 0; i < names.length(); i++) {
                String k = names.getString(i); Object v = j.get(k);
                if (k.equals("url") && v instanceof String) {
                    String u = (String) v;
                    if (u.startsWith("http://") || u.startsWith("https://")) out.add(u);
                } else collectUrls(v, out);
            }
        } else if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) collectUrls(a.get(i), out);
        }
    }

    void showCookies() {
        cookiesList.removeAllViews();
        long now = System.currentTimeMillis() / 1000;
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        int shown = 0;
        if (cookieRows != null) for (String[] r : cookieRows) {
            if (!seen.add(r[0])) continue;
            long exp = normalizeExpiry(Long.parseLong(r[4]));
            String when = exp <= now ? "منتهية" : "تنتهي " + fmt.format(new Date(exp * 1000));
            cookiesList.addView(caption(r[0] + "  •  " + when));
            if (++shown >= 100) break;
        }
        if (sessionUrls != null) for (String u : sessionUrls) {
            if (shown >= 100) break;
            cookiesList.addView(caption("🗂 " + u)); shown++;
        }
        cookiesTitle.setVisibility(shown > 0 ? View.VISIBLE : View.GONE);
    }

    String buildCookiesTxt() {
        long now = System.currentTimeMillis() / 1000;
        StringBuilder sb = new StringBuilder(
            "# Netscape HTTP Cookie File\n# Exported locally. Treat as passwords: import then delete.\n");
        for (String[] r : cookieRows) {
            long exp = normalizeExpiry(Long.parseLong(r[4]));
            if (exp <= now) continue; // expired cookies cannot restore a session
            String host = r[0];
            if ("1".equals(r[6])) sb.append("#HttpOnly_");
            sb.append(host).append('\t')
              .append(host.startsWith(".") ? "TRUE" : "FALSE").append('\t')
              .append(r[3]).append('\t')
              .append("1".equals(r[5]) ? "TRUE" : "FALSE").append('\t')
              .append(exp).append('\t').append(r[1]).append('\t').append(r[2]).append('\n');
        }
        return sb.toString();
    }

    // EditThisCookie / Cookie-Editor JSON array format for Chromium/Brave
    // cookie import extensions. Expired cookies are skipped.
    String buildCookiesJson() throws Exception { return cookiesJsonFor(cookieRows); }

    String cookiesJsonFor(List<String[]> rows) throws Exception {
        long now = System.currentTimeMillis() / 1000;
        JSONArray arr = new JSONArray();
        for (String[] r : rows) {
            long exp = normalizeExpiry(Long.parseLong(r[4]));
            if (exp <= now) continue;
            String host = r[0];
            JSONObject o = new JSONObject();
            o.put("name", r[1]); o.put("value", r[2]); o.put("domain", host);
            o.put("path", r[3].isEmpty() ? "/" : r[3]);
            o.put("secure", "1".equals(r[5])); o.put("httpOnly", "1".equals(r[6]));
            o.put("expirationDate", (double) exp);
            o.put("hostOnly", !host.startsWith(".")); o.put("session", false);
            o.put("storeId", "0"); arr.put(o);
        }
        return arr.toString(2);
    }

    static String siteKey(String host) {
        String h = nz(host).trim().toLowerCase(Locale.US);
        while (h.startsWith(".")) h = h.substring(1);
        return h.isEmpty() ? "unknown" : h;
    }
    static String sanitizeFileName(String domain) {
        String n = siteKey(domain).replaceAll("[^a-z0-9.-]", "_")
                .replaceAll("\\.{2,}", ".").replaceAll("^[-.]+", "").replaceAll("[-.]+$", "");
        if (n.isEmpty()) n = "unknown";
        if (n.length() > 100) n = n.substring(0, 100);
        return n + ".json";
    }

    // One small JSON per domain into a user-picked folder (SAF tree), so a
    // single site's session can be imported without exposing all cookies.
    int exportCookiesPerSite(Uri treeUri) throws Exception {
        long now = System.currentTimeMillis() / 1000;
        Map<String, List<String[]>> bySite = new LinkedHashMap<>();
        for (String[] r : cookieRows) {
            if (normalizeExpiry(Long.parseLong(r[4])) <= now) continue;
            String k = siteKey(r[0]);
            if (!bySite.containsKey(k)) bySite.put(k, new ArrayList<String[]>());
            bySite.get(k).add(r);
        }
        Uri treeDoc = DocumentsContract.buildDocumentUriUsingTree(treeUri,
                DocumentsContract.getTreeDocumentId(treeUri));
        LinkedHashSet<String> used = new LinkedHashSet<>();
        int files = 0;
        for (Map.Entry<String, List<String[]>> e : bySite.entrySet()) {
            String name = sanitizeFileName(e.getKey());
            String base = name.substring(0, name.length() - 5);
            int n = 2;
            while (!used.add(name)) name = base + "-" + (n++) + ".json";
            Uri doc = DocumentsContract.createDocument(getContentResolver(), treeDoc,
                    "application/json", name);
            if (doc == null) throw new Exception("تعذّر إنشاء " + name);
            write(doc, cookiesJsonFor(e.getValue()));
            files++;
        }
        return files;
    }

    String buildLinksTxt() {
        long now = System.currentTimeMillis() / 1000;
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        StringBuilder sb = new StringBuilder(
            "# Links only do not log you in. Import cookies.txt into your browser first.\n"
            + "# Session validity is decided by each site; expired/revoked sessions will ask to sign in.\n");
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        if (sessionUrls != null) for (String u : sessionUrls)
            if (seen.add(u)) sb.append(u).append('\n');
        if (cookieRows != null) for (String[] r : cookieRows) {
            String host = r[0].startsWith(".") ? r[0].substring(1) : r[0];
            String u = "https://" + host + "/";
            long exp = normalizeExpiry(Long.parseLong(r[4]));
            if (seen.add(u)) sb.append(u).append("  # cookie ")
                    .append(exp <= now ? "expired" : "expires " + fmt.format(new Date(exp * 1000)))
                    .append('\n');
        }
        return sb.toString();
    }

    // moz_cookies.expiry is seconds since epoch, but some profiles/sites store
    // ms/us or absurd far-future values (year 2286/9999) that Brave rejects and
    // display as a nonsense year. Normalize magnitude, cap at now+400 days
    // (Chromium cookie lifetime cap).
    static long normalizeExpiry(long exp) {
        if (exp > 500_000_000_000_000L) exp /= 1_000_000L;      // microseconds
        else if (exp > 500_000_000_000L) exp /= 1_000L;          // milliseconds
        long cap = System.currentTimeMillis() / 1000 + 400L * 24 * 3600;
        return Math.min(exp, cap);
    }

    static String nz(String s) { return s == null ? "" : s; }

    void secureDelete(File f) {
        try {
            if (f.exists()) {
                long len = f.length();
                try (FileOutputStream out = new FileOutputStream(f)) {
                    byte[] zeros = new byte[8192];
                    for (long w = 0; w < len; w += zeros.length)
                        out.write(zeros, 0, (int) Math.min(zeros.length, len - w));
                }
                f.delete();
            }
        } catch (Exception ignored) { }
    }

    // Mozilla sessionstore.jsonlz4: "mozLz40\0" + uint32 LE size + LZ4 block.
    static class MozLz4 {
        static byte[] decompress(byte[] in) throws Exception {
            byte[] magic = {'m','o','z','L','z','4','0',0};
            if (in.length < 12) throw new Exception("sessionstore file too small");
            for (int i = 0; i < 8; i++)
                if (in[i] != magic[i]) throw new Exception("Not a sessionstore.jsonlz4 file");
            int size = (in[8] & 0xFF) | ((in[9] & 0xFF) << 8)
                    | ((in[10] & 0xFF) << 16) | ((in[11] & 0xFF) << 24);
            if (size < 0 || size > 64 * 1024 * 1024) throw new Exception("Bad session size");
            byte[] out = new byte[size];
            int ip = 12, op = 0;
            while (ip < in.length) {
                int token = in[ip++] & 0xFF;
                int lit = token >>> 4;
                if (lit == 15) { int b; do { b = in[ip++] & 0xFF; lit += b; } while (b == 255); }
                System.arraycopy(in, ip, out, op, lit); ip += lit; op += lit;
                if (ip >= in.length) break;
                int offset = (in[ip] & 0xFF) | ((in[ip + 1] & 0xFF) << 8); ip += 2;
                if (offset == 0 || offset > op) throw new Exception("Bad LZ4 offset");
                int match = token & 0x0F;
                if (match == 15) { int b; do { b = in[ip++] & 0xFF; match += b; } while (b == 255); }
                match += 4;
                for (int i = 0; i < match; i++) { out[op] = out[op - offset]; op++; }
            }
            if (op != size) throw new Exception("Session decompress size mismatch");
            return out;
        }
    }

    View infoBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(12), dp(12), dp(12));
        bar.setBackground(rounded(dark ? 0xFF0C2E4A : BRAND_TINT, 0, 4));
        TextView icon = new TextView(this);
        icon.setText("ⓘ");
        icon.setTextSize(16);
        icon.setTextColor(dark ? 0xFF9CC8F0 : BRAND);
        LinearLayout.LayoutParams ip = wrap(); ip.setMarginEnd(dp(8));
        icon.setLayoutParams(ip);
        bar.addView(icon);
        status = new TextView(this);
        status.setText("اختر الملفين من مجلد نسخة Firefox الاحتياطية على هذا الهاتف.");
        status.setTextSize(14);
        status.setTextColor(text1);
        bar.addView(status, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.bottomMargin = dp(16);
        bar.setLayoutParams(p);
        return bar;
    }

    LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    LinearLayout.LayoutParams fullBtn() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
    }

    void showResults() {
        resultsList.removeAllViews();
        resultsTitle.setText("النتيجة  •  " + rows.size() + " تسجيل دخول");
        for (final String[] r : rows) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView site = bodyText(r[0]);
            site.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            texts.addView(site);
            texts.addView(caption(r[1] + "   •   ••••••••"));
            row.addView(texts, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            Button copy = secondaryButton("نسخ كلمة السر");
            copy.setTextSize(12);
            copy.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    final ClipboardManager cm = (ClipboardManager)
                            getSystemService(Context.CLIPBOARD_SERVICE);
                    ClipData clip = ClipData.newPlainText("password", r[2]);
                    if (Build.VERSION.SDK_INT >= 33) {
                        PersistableBundle extras = new PersistableBundle();
                        extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
                        clip.getDescription().setExtras(extras);
                    }
                    cm.setPrimaryClip(clip);
                    toast("نُسخت كلمة سر " + r[0] + " — تُمسح من الحافظة بعد 30 ثانية");
                    new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                        public void run() {
                            try {
                                ClipData cur = cm.getPrimaryClip();
                                if (cur != null && cur.getItemCount() > 0
                                        && r[2].equals(String.valueOf(cur.getItemAt(0).getText()))) {
                                    if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip();
                                    else cm.setPrimaryClip(ClipData.newPlainText("", ""));
                                }
                            } catch (Exception ignored) { }
                        }
                    }, 30000);
                }
            });
            row.addView(copy);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rp.topMargin = dp(8); rp.bottomMargin = dp(8);
            row.setLayoutParams(rp);
            resultsList.addView(row);
            resultsList.addView(divider());
        }
        resultsCard.setVisibility(View.VISIBLE);
    }

    // ---------- Actions (functionality unchanged) ----------

    void pick(int code) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, code);
    }

    void save(int code, String name, String type) {
        if (rows == null || rows.isEmpty()) { toast("فك التشفير أولاً"); return; }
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
            if (code == PICK_LOGINS) {
                loginsUri = uri; badgeDone(badge1);
                loginsState.setText("✓ تم الاختيار");
                loginsState.setTextColor(SUCCESS);
                status.setText("تم اختيار logins.json. الآن اختر key4.db.");
            } else if (code == PICK_KEY) {
                keyUri = uri; badgeDone(badge2);
                keyState.setText("✓ تم الاختيار");
                keyState.setTextColor(SUCCESS);
                status.setText("تم اختيار key4.db. اضغط «فك التشفير».");
            } else if (code == SAVE_CSV) {
                write(uri, buildCsv());
                status.setText("حُفظ CSV (" + rows.size() + "). استورده في Brave ثم احذفه.");
            } else if (code == PICK_COOKIES) {
                importCookies(uri);
            } else if (code == PICK_SESSION) {
                importSession(uri);
            } else if (code == SAVE_COOKIES) {
                write(uri, buildCookiesTxt());
                status.setText("حُفظ cookies.txt. استورده في المتصفح ثم احذفه فوراً.");
            } else if (code == SAVE_COOKIES_JSON) {
                write(uri, buildCookiesJson());
                status.setText("حُفظ cookies.json. استورده في Brave بإضافة موثوقة ثم احذفه فوراً.");
            } else if (code == SAVE_COOKIES_PER_SITE) {
                int n = exportCookiesPerSite(uri);
                status.setText("حُفظ " + n + " ملف JSON منفصل، ملف لكل موقع. استورد ملف الموقع المفتوح فقط ثم احذف الملفات بعد الانتهاء.");
            } else if (code == SAVE_LINKS) {
                write(uri, buildLinksTxt());
                status.setText("حُفظ links.txt. افتح الروابط بعد استيراد الكوكيز.");
            } else if (code == SAVE_TXT) {
                write(uri, buildTxt());
                status.setText("حُفظ TXT (" + rows.size() + "). احتفظ به في مكان خاص.");
            }
        } catch (Exception e) {
            status.setText("خطأ: " + e.getMessage());
        }
    }

    void decrypt() {
        File keyFile = null;
        try {
            if (loginsUri == null || keyUri == null) { toast("اختر الملفين أولاً"); return; }
            keyFile = copyToCache(keyUri, "key4.db");
            String json = new String(readAll(loginsUri), StandardCharsets.UTF_8);
            rows = Decryptor.decryptAll(keyFile, json, passBox.getText().toString());
            badgeDone(badge3);
            status.setText("تم فك تشفير " + rows.size() + " تسجيل دخول. الآن صدّر CSV أو TXT.");
            showResults();
        } catch (Exception e) {
            status.setText("خطأ: " + e.getMessage());
        } finally {
            if (keyFile != null) secureDelete(keyFile);
            if (passBox != null) passBox.setText("");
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
            if (root.tag != 0x30 || root.children.size() != 2)
                throw new Exception("Bad PBE structure in key4.db");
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
                return unpad(crypt("DESede/CBC/NoPadding", "DESede",
                        Arrays.copyOfRange(k, 0, 24),
                        Arrays.copyOfRange(k, k.length - 8, k.length), cipher), 8);
            }
            if (oid.equals("1.2.840.113549.1.5.13")) { // PBES2
                Node pbes2 = alg.children.get(1);
                Node kdf = pbes2.children.get(0);
                if (!Node.oid(kdf.children.get(0).value).equals("1.2.840.113549.1.5.12"))
                    throw new Exception("Unsupported PBES2 KDF");
                Node params = kdf.children.get(1);
                byte[] entrySalt = params.children.get(0).value;
                int iterations = (int) Node.intVal(params.children.get(1).value);
                if (iterations <= 0) throw new Exception("Bad PBKDF2 iteration count");
                Node enc = pbes2.children.get(1);
                String encOid = Node.oid(enc.children.get(0).value);
                int keyLength = encOid.equals("2.16.840.1.101.3.4.1.42") ? 32
                        : encOid.equals("2.16.840.1.101.3.4.1.22") ? 24
                        : encOid.equals("2.16.840.1.101.3.4.1.2") ? 16 : 0;
                if (keyLength == 0) throw new Exception("Unsupported PBES2 cipher: " + encOid);
                // RFC 8018: keyLength and prf are optional; absent PRF means
                // hmacWithSHA1. Parse by position/type, branch on the PRF OID.
                String prf = "HmacSHA1";
                for (int i = 2; i < params.children.size(); i++) {
                    Node opt = params.children.get(i);
                    if (opt.tag == 0x02) keyLength = (int) Node.intVal(opt.value);
                    else if (opt.tag == 0x30 && !opt.children.isEmpty()) {
                        String prfOid = Node.oid(opt.children.get(0).value);
                        if (prfOid.equals("1.2.840.113549.2.9")) prf = "HmacSHA256";
                        else if (prfOid.equals("1.2.840.113549.2.7")) prf = "HmacSHA1";
                        else throw new Exception("Unsupported PBKDF2 PRF: " + prfOid);
                    }
                }
                if (keyLength <= 0 || keyLength > 64) throw new Exception("Bad PBKDF2 key length");
                // NSS stores a 14-byte IV content; the AES IV is the whole
                // OCTET STRING TLV (header + content). Derive it from the
                // parsed node, never hardcode 04 0E.
                Node ivNode = enc.children.get(1);
                byte[] iv = ivNode.raw.length == 16 ? ivNode.raw
                        : ivNode.value.length == 16 ? ivNode.value : null;
                if (iv == null) throw new Exception("Bad PBES2 IV length");
                // NSS pre-hash is always SHA-1(globalSalt + password),
                // including the empty password when none was set.
                byte[] passwordHash = sha("SHA-1", concat(globalSalt, masterBytes));
                byte[] key = pbkdf2(passwordHash, entrySalt, iterations, keyLength, prf);
                return unpad(crypt("AES/CBC/NoPadding", "AES", key, iv, cipher), 16);
            }
            throw new Exception("Unsupported encryption algorithm: " + oid);
        }

        static String decryptField(String base64, byte[] masterKey) throws Exception {
            Node root = Node.parseAll(Base64.decode(base64, Base64.DEFAULT));
            Node alg = null, cipherNode = null;
            // Default SDR form: SEQUENCE{alg, cipher}. Three-element form
            // SEQUENCE{OCTET keyID, alg, cipher} only as a structural fallback.
            if (root.tag == 0x30 && root.children.size() == 2
                    && isSdrAlg(root.children.get(0)) && root.children.get(1).tag == 0x04) {
                alg = root.children.get(0); cipherNode = root.children.get(1);
            } else if (root.tag == 0x30 && root.children.size() == 3
                    && root.children.get(0).tag == 0x04
                    && isSdrAlg(root.children.get(1)) && root.children.get(2).tag == 0x04) {
                alg = root.children.get(1); cipherNode = root.children.get(2);
            } else throw new Exception("Bad SDR structure in logins.json");
            String oid = Node.oid(alg.children.get(0).value);
            byte[] iv = alg.children.get(1).value;
            byte[] cipher = cipherNode.value;
            byte[] plain;
            if (oid.equals("1.2.840.113549.3.7")) {
                if (masterKey.length < 24 || iv.length != 8)
                    throw new Exception("Bad 3DES SDR key/IV");
                plain = unpad(crypt("DESede/CBC/NoPadding", "DESede",
                        Arrays.copyOfRange(masterKey, 0, 24), iv, cipher), 8);
            } else if (oid.equals("2.16.840.1.101.3.4.1.42")) {
                if (masterKey.length < 32 || iv.length != 16)
                    throw new Exception("Bad AES SDR key/IV");
                plain = unpad(crypt("AES/CBC/NoPadding", "AES",
                        Arrays.copyOfRange(masterKey, 0, 32), iv, cipher), 16);
            } else throw new Exception("Unsupported login encryption: " + oid);
            return new String(plain, StandardCharsets.UTF_8);
        }

        static boolean isSdrAlg(Node n) {
            try {
                if (n.tag != 0x30 || n.children.size() != 2
                        || n.children.get(0).tag != 0x06 || n.children.get(1).tag != 0x04)
                    return false;
                String oid = Node.oid(n.children.get(0).value);
                return oid.equals("1.2.840.113549.3.7")
                        || oid.equals("2.16.840.1.101.3.4.1.42");
            } catch (Exception e) { return false; }
        }

        // Strict PKCS#7: every pad byte must equal the pad length.
        static byte[] unpad(byte[] plain, int blockSize) throws Exception {
            if (plain.length == 0 || plain.length % blockSize != 0)
                throw new Exception("Bad padding (wrong Primary Password?)");
            int pad = plain[plain.length - 1] & 0xFF;
            if (pad < 1 || pad > blockSize || pad > plain.length)
                throw new Exception("Bad padding (wrong Primary Password?)");
            for (int i = plain.length - pad; i < plain.length; i++)
                if ((plain[i] & 0xFF) != pad)
                    throw new Exception("Bad padding (wrong Primary Password?)");
            return Arrays.copyOfRange(plain, 0, plain.length - pad);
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

        static byte[] pbkdf2(byte[] password, byte[] salt, int iterations, int keyLength, String prf) throws Exception {
            Mac mac = Mac.getInstance(prf);
            mac.init(new SecretKeySpec(password, prf));
            int hashLen = mac.getMacLength();
            byte[] result = new byte[keyLength];
            int blocks = (keyLength + hashLen - 1) / hashLen;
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
                System.arraycopy(t, 0, result, (block - 1) * hashLen,
                        Math.min(hashLen, keyLength - (block - 1) * hashLen));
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
        byte[] raw; // full TLV encoding
        List<Node> children = new ArrayList<>();

        static Node parseAll(byte[] data) { int[] pos = {0}; return parse(data, pos); }

        static Node parse(byte[] data, int[] pos) {
            Node n = new Node();
            int start = pos[0];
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
            n.raw = Arrays.copyOfRange(data, start, pos[0]);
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
