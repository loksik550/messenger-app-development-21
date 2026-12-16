package ru.nova.messenger;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.provider.MediaStore;
import android.webkit.ValueCallback;
import android.webkit.WebView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import com.getcapacitor.Bridge;
import com.getcapacitor.BridgeWebChromeClient;

import java.util.ArrayList;
import java.util.List;

/**
 * Выбор фото и видео через Галерею телефона.
 * Стандартный запрос Android 13+ подменяет окном Google, где нет Галереи Samsung и других приложений.
 * Здесь Android предлагает выбрать приложение: Галерея, Google Фото, Файлы.
 */
public class NovaChromeClient extends BridgeWebChromeClient {

    private final Bridge bridge;
    private ValueCallback<Uri[]> pending;
    private final ActivityResultLauncher<Intent> galleryLauncher;

    public NovaChromeClient(Bridge bridge) {
        super(bridge);
        this.bridge = bridge;
        this.galleryLauncher = bridge.registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            r -> deliver(r.getResultCode(), r.getData())
        );
    }

    @Override
    public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> callback, FileChooserParams params) {
        try {
            if (params.isCaptureEnabled()) return super.onShowFileChooser(webView, callback, params);
            boolean image = false, video = false, other = false;
            String[] types = params.getAcceptTypes();
            if (types != null) {
                for (String raw : types) {
                    if (raw == null) continue;
                    for (String t : raw.split(",")) {
                        t = t.trim().toLowerCase();
                        if (t.isEmpty()) continue;
                        if (t.startsWith("image/")) image = true;
                        else if (t.startsWith("video/")) video = true;
                        else other = true;
                    }
                }
            }
            if (other || (!image && !video)) return super.onShowFileChooser(webView, callback, params);
            boolean multiple = params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE;

            Intent pick = new Intent(Intent.ACTION_PICK);
            if (image && video) {
                pick.setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "*/*");
                pick.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
            } else if (video) {
                pick.setDataAndType(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "video/*");
            } else {
                pick.setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*");
            }
            if (multiple) pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);

            Activity act = bridge.getActivity();
            if (pick.resolveActivity(act.getPackageManager()) == null) {
                return super.onShowFileChooser(webView, callback, params);
            }

            Intent files = new Intent(Intent.ACTION_GET_CONTENT);
            files.addCategory(Intent.CATEGORY_OPENABLE);
            files.setType(image && video ? "*/*" : video ? "video/*" : "image/*");
            if (image && video) files.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
            if (multiple) files.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);

            Intent chooser = Intent.createChooser(pick, video && !image ? "Выберите видео" : "Выберите фото");
            chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{files});

            if (pending != null) {
                try { pending.onReceiveValue(null); } catch (Exception ignored) { }
            }
            pending = callback;
            galleryLauncher.launch(chooser);
            return true;
        } catch (ActivityNotFoundException e) {
            pending = null;
            return super.onShowFileChooser(webView, callback, params);
        } catch (Exception e) {
            pending = null;
            return super.onShowFileChooser(webView, callback, params);
        }
    }

    /** Окно ввода текста: показываем уже написанный текст, а не пустое поле. */
    @Override
    public boolean onJsPrompt(WebView view, String url, String message, String defaultValue, final android.webkit.JsPromptResult result) {
        Activity act = bridge.getActivity();
        if (act == null || act.isFinishing()) return true;
        try {
            final android.widget.EditText input = new android.widget.EditText(view.getContext());
            if (defaultValue != null) {
                input.setText(defaultValue);
                input.setSelection(input.getText().length());
            }
            int pad = (int) (20 * view.getResources().getDisplayMetrics().density);
            android.widget.FrameLayout box = new android.widget.FrameLayout(view.getContext());
            box.setPadding(pad, 0, pad, 0);
            box.addView(input);
            new android.app.AlertDialog.Builder(view.getContext())
                .setMessage(message)
                .setView(box)
                .setPositiveButton("Готово", (d, w) -> { d.dismiss(); result.confirm(input.getText().toString()); })
                .setNegativeButton("Отмена", (d, w) -> { d.dismiss(); result.cancel(); })
                .setOnCancelListener(d -> result.cancel())
                .show();
            return true;
        } catch (Exception e) {
            return super.onJsPrompt(view, url, message, defaultValue, result);
        }
    }

    private void deliver(int code, Intent data) {
        ValueCallback<Uri[]> cb = pending;
        pending = null;
        if (cb == null) return;
        Uri[] result = null;
        try {
            if (code == Activity.RESULT_OK && data != null) {
                List<Uri> list = new ArrayList<>();
                ClipData clip = data.getClipData();
                if (clip != null) {
                    for (int i = 0; i < clip.getItemCount(); i++) {
                        Uri u = clip.getItemAt(i).getUri();
                        if (u != null) list.add(u);
                    }
                }
                if (list.isEmpty() && data.getData() != null) list.add(data.getData());
                if (!list.isEmpty()) result = list.toArray(new Uri[0]);
            }
        } catch (Exception ignored) {
        }
        cb.onReceiveValue(result);
    }
}