package mi.tiktokmi;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** A bundled cat picture and sound, available without network access. */
public final class Cats {

    private Cats() {}

    private static final int NEEDED = 5;
    private static final long GAP = 1000;


    /** One cat: a photograph, what it is called, and who brought it. */
    private static final class Cat {
        final String photo;
        final String name;
        final String from;

        Cat(String photo, String name, String from) {
            this.photo = photo;
            this.name = name;
            this.from = from;
        }
    }

    private static volatile List<Cat> known = new ArrayList<Cat>();
    private static int taps;
    private static long lastTap;

    // ------------------------------------------------------------- the taps

    /**
     * A tap on the heading. Squashes it a little, and on the fifth in a row
     * finds a cat.
     */
    public static void tapped(final View heading) {
        long now = android.os.SystemClock.uptimeMillis();
        taps = now - lastTap > GAP ? 1 : taps + 1;
        lastTap = now;

        try {
            heading.animate().scaleY(0.82f).scaleX(1.04f).setDuration(90)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            heading.animate().scaleY(1f).scaleX(1f).setDuration(160).start();
                        }
                    }).start();
        } catch (Throwable ignored) {
        }

        meow(heading.getContext());

        if (taps < NEEDED) {
            fetch(heading.getContext());   // start early, so it is there in time
            return;
        }
        taps = 0;
        show(heading.getContext());
    }

    /**
     * The meow sound, which rides inside the apk.
     *
     * A player per tap rather than one kept around: tapping quickly should
     * overlap rather than cut the last one off, and each lets itself go when
     * it has finished.
     */
    private static void meow(final Context context) {
        try {
            // Copied out of the apk the first time and played from a file.
            // An asset can be played in place only when it was stored without
            // compression, and this one is not -- which is why the first
            // version of this made no sound at all.
            final File sound = new File(context.getFilesDir(), "tiktokmi/meow.ogg");
            if (!sound.isFile()) {
                java.io.InputStream in = context.getAssets().open("tiktokmi/meow.ogg");
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
                in.close();
                Net.save(sound, out.toByteArray());
            }
            if (!sound.isFile()) return;

            final android.media.MediaPlayer player = new android.media.MediaPlayer();
            player.setDataSource(sound.getAbsolutePath());
            player.setOnCompletionListener(
                    new android.media.MediaPlayer.OnCompletionListener() {
                        @Override
                        public void onCompletion(android.media.MediaPlayer done) {
                            done.release();
                        }
                    });
            player.prepare();
            player.start();
        } catch (Throwable error) {
            Diary.note("meow: " + error);
        }
    }

    // --------------------------------------------------------- the list

    private static void fetch(final Context context) {
        if (!known.isEmpty()) return;
        List<Cat> local = new ArrayList<Cat>();
        local.add(new Cat("tilcayo.png", "Tilcayo", ""));
        known = local;
    }

    private static boolean apply(byte[] json) {
        try {
            JSONArray list = new JSONArray(new String(json, "UTF-8"));
            List<Cat> built = new ArrayList<Cat>();
            String language = Locale.getDefault().getLanguage();
            for (int i = 0; i < list.length(); i++) {
                JSONObject one = list.optJSONObject(i);
                if (one == null) continue;
                String photo = one.optString("photo", "");
                if (photo.length() == 0) continue;
                String name = one.optString("name_" + language, "");
                if (name.length() == 0) name = one.optString("name", "");
                built.add(new Cat(photo, name, one.optString("from", "")));
            }
            if (built.isEmpty()) return false;
            known = built;
            return true;
        } catch (Throwable error) {
            Diary.note("cats: " + error);
            return false;
        }
    }

    // --------------------------------------------------------- the window

    private static void show(final Context context) {
        final List<Cat> all = known;
        if (all.isEmpty()) {
            fetch(context);
            Screen.say(Text.CAT_WAIT);
            return;
        }
        final Cat cat = all.get((int) (Math.random() * all.size()));

        Net.away("cat", new Runnable() {
            @Override
            public void run() {
                final byte[] raw = picture(context, cat.photo);
                if (raw == null) return;
                new android.os.Handler(android.os.Looper.getMainLooper()).post(
                        new Runnable() {
                            @Override
                            public void run() {
                                draw(context, cat, raw);
                            }
                        });
            }
        });
    }

    /** The bundled tilcayo picture for the widget. */
    static byte[] fat(Context context) {
        return picture(context, "tilcayo.png");
    }

    private static byte[] picture(Context context, String path) {
        if (!"tilcayo.png".equals(path)) return null;
        for (int i = 0; i < Shots.KEYS.length; i++) if ("tilcayo".equals(Shots.KEYS[i])) {
            StringBuilder png = new StringBuilder();
            for (String part : Shots.PNG[i]) png.append(part);
            return android.util.Base64.decode(png.toString(), android.util.Base64.DEFAULT);
        }
        return null;
    }

    private static String name(String path) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            out.append(Character.isLetterOrDigit(c) || c == '.' ? c : '_');
        }
        String cleaned = out.toString();
        // "." and ".." are not names, they are places
        return cleaned.replace("..", "__");
    }

    private static void draw(Context context, Cat cat, byte[] raw) {
        try {
            Bitmap bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.length);
            if (bitmap == null) return;
            Skin skin = Skin.remembered(context);

            Dialog dialog = new Dialog(context);
            Window window = dialog.getWindow();
            if (window != null) {
                dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.setDimAmount(0.7f);
            }

            LinearLayout card = new LinearLayout(context);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 14));
            GradientDrawable background = new GradientDrawable();
            background.setColor(skin.card);
            background.setCornerRadius(Math.max(skin.radius, dp(context, 18)));
            card.setBackground(background);

            ImageView photo = new ImageView(context);
            photo.setImageBitmap(bitmap);
            photo.setAdjustViewBounds(true);
            photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            card.addView(photo, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            if (cat.name.length() > 0) {
                TextView name = new TextView(context);
                name.setText(cat.name);
                name.setTextColor(skin.text);
                name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
                name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                name.setGravity(Gravity.CENTER);
                name.setPadding(0, dp(context, 12), 0, 0);
                card.addView(name);
            }

            if (cat.from.length() > 0) {
                TextView from = new TextView(context);
                from.setText(Text.CAT_FROM + " " + cat.from);
                from.setTextColor(skin.muted());
                from.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                from.setGravity(Gravity.CENTER);
                from.setPadding(0, dp(context, 2), 0, 0);
                card.addView(from);
            }

            dialog.setContentView(card);
            dialog.setCanceledOnTouchOutside(true);
            dialog.show();

            if (window != null) {
                WindowManager.LayoutParams params = window.getAttributes();
                params.width = Math.min(dp(context, 340),
                        (int) (context.getResources().getDisplayMetrics().widthPixels * 0.88f));
                params.gravity = Gravity.CENTER;
                window.setAttributes(params);
            }
        } catch (Throwable error) {
            Diary.note("cats: " + error);
        }
    }

    private static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
