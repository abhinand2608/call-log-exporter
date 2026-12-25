package com.local.callexporter;

import android.app.Activity;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ScreenshotOcrActivity extends AppCompatActivity {

    private static final Pattern TIME_PATTERN = Pattern.compile("\\b(1[0-2]|0?[1-9]):[0-5][0-9](?::[0-5][0-9])?\\s*(?:AM|PM|am|pm)|\\b([01]?[0-9]|2[0-3]):[0-5][0-9](?::[0-5][0-9])?\\b");
    private static final Pattern MEDIA_PATTERN = Pattern.compile("\\b([\\w\\-.]+\\.(?:jpg|jpeg|png|gif|webp|mp4|mkv|pdf|mp3|ogg|opus|wav|doc|docx|zip))\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern DATE_PATTERN = Pattern.compile(
            "^(today|yesterday|monday|tuesday|wednesday|thursday|friday|saturday|sunday|" +
            "\\d{1,2}[/-]\\d{1,2}[/-]\\d{2,4}|" +
            "(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\s+\\d{1,2}(?:,?\\s+\\d{4})?|" +
            "\\d{1,2}\\s+(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*(?:\\s+\\d{4})?)$",
            Pattern.CASE_INSENSITIVE
    );

    private static class ChatMessage {
        int screenshotIndex, absoluteTopY;
        long sortTimestampMs;
        String appType, dateLabel, timeLabel, sender, text, media;
    }

    private Spinner appTypeSpinner, formatSpinner;
    private EditText otherNameInput, myNameInput;
    private CheckBox enhanceLowQualityCheck, longScreenshotTileCheck;
    private Button pickImagesBtn, exportBtn, shareBtn;
    private TextView statusText, previewText;

    private final List<ChatMessage> parsedMessages = new ArrayList<>();
    private Uri lastExportUri = null;
    private ActivityResultLauncher<Intent> imagePickerLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        imagePickerLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                        List<Uri> uris = new ArrayList<>();
                        Intent data = result.getData();
                        if (data.getClipData() != null) {
                            ClipData clip = data.getClipData();
                            for (int i = 0; i < clip.getItemCount(); i++) {
                                uris.add(clip.getItemAt(i).getUri());
                            }
                        } else if (data.getData() != null) {
                            uris.add(data.getData());
                        }
                        if (!uris.isEmpty()) runBatchOcr(uris);
                    }
                }
        );

        buildUi();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#F4F6F9"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(36, 36, 36, 48);

        TextView title = new TextView(this);
        title.setText("Offline Screenshot OCR Reader Pro");
        title.setTextSize(20f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.parseColor("#1A202C"));

        TextView sub = new TextView(this);
        sub.setText("Exports exact dd/mm/yyyy, h:mm am/pm - Sender: Message & CSV schema");
        sub.setTextSize(12.5f);
        sub.setTextColor(Color.parseColor("#4A5568"));
        sub.setPadding(0, 4, 0, 20);

        root.addView(title);
        root.addView(sub);

        LinearLayout card1 = createCard();
        card1.addView(makeHeader("1. Screenshot Source & Names"));
        card1.addView(makeLabel("Chat App Format:"));
        appTypeSpinner = new Spinner(this);
        appTypeSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Auto-Detect (SMS / Telegram / WhatsApp)", "Telegram", "SMS / Messages", "WhatsApp"}));
        card1.addView(appTypeSpinner);

        card1.addView(makeLabel("Other Person's Name (Left Bubbles / Receiver):"));
        otherNameInput = new EditText(this);
        otherNameInput.setHint("e.g. Friend");
        card1.addView(otherNameInput);

        card1.addView(makeLabel("Your Name (Right Bubbles / Sender):"));
        myNameInput = new EditText(this);
        myNameInput.setText("Abhinand");
        card1.addView(myNameInput);
        root.addView(card1);

        LinearLayout card2 = createCard();
        card2.addView(makeHeader("2. Advanced OCR Engine Options"));
        longScreenshotTileCheck = new CheckBox(this);
        longScreenshotTileCheck.setText("Enable Long-Screenshot Tiling");
        longScreenshotTileCheck.setChecked(true);
        card2.addView(longScreenshotTileCheck);

        enhanceLowQualityCheck = new CheckBox(this);
        enhanceLowQualityCheck.setText("Enhance Low-Quality Images (upscale + contrast + grayscale)");
        enhanceLowQualityCheck.setChecked(true);
        card2.addView(enhanceLowQualityCheck);

        card2.addView(makeLabel("Export Format:"));
        formatSpinner = new Spinner(this);
        formatSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Readable Chat Transcript (.txt)", "CSV Spreadsheet (.csv)", "Excel Workbook (.xls)", "JSON Structured Data (.json)"}));
        card2.addView(formatSpinner);
        root.addView(card2);

        pickImagesBtn = new Button(this);
        pickImagesBtn.setText("Select Screenshots (Single or Batch)");
        pickImagesBtn.setAllCaps(false);
        pickImagesBtn.setBackgroundColor(Color.parseColor("#2B6CB0"));
        pickImagesBtn.setTextColor(Color.WHITE);

        exportBtn = new Button(this);
        exportBtn.setText("Export Parsed Chat to Downloads");
        exportBtn.setAllCaps(false);
        exportBtn.setBackgroundColor(Color.parseColor("#2F855A"));
        exportBtn.setTextColor(Color.WHITE);
        exportBtn.setEnabled(false);

        shareBtn = new Button(this);
        shareBtn.setText("Share Last Exported Chat File");
        shareBtn.setAllCaps(false);
        shareBtn.setEnabled(false);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 10, 0, 10);
        pickImagesBtn.setLayoutParams(lp);
        exportBtn.setLayoutParams(lp);

        root.addView(pickImagesBtn);
        root.addView(exportBtn);
        root.addView(shareBtn);

        LinearLayout card3 = createCard();
        card3.addView(makeHeader("3. OCR Status & Preview"));
        statusText = new TextView(this);
        statusText.setText("Tap 'Select Screenshots' to scan offline.");
        statusText.setTextSize(13.5f);
        card3.addView(statusText);

        previewText = new TextView(this);
        previewText.setTypeface(Typeface.MONOSPACE);
        previewText.setTextSize(12f);
        previewText.setPadding(0, 16, 0, 0);
        previewText.setVisibility(View.GONE);
        card3.addView(previewText);
        root.addView(card3);

        scroll.addView(root);
        setContentView(scroll);

        pickImagesBtn.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            imagePickerLauncher.launch(intent);
        });

        exportBtn.setOnClickListener(v -> exportParsedChat());
        shareBtn.setOnClickListener(v -> {
            if (lastExportUri != null) {
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("*/*");
                share.putExtra(Intent.EXTRA_STREAM, lastExportUri);
                share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(share, "Share OCR Chat Export"));
            }
        });
    }

    private void runBatchOcr(List<Uri> imageUris) {
        pickImagesBtn.setEnabled(false);
        exportBtn.setEnabled(false);
        statusText.setText("Scanning " + imageUris.size() + " screenshot(s) offline with ML Kit...");

        final String appLabel = appTypeSpinner.getSelectedItem().toString();
        final String otherName = otherNameInput.getText().toString().trim().isEmpty() ? "Friend" : otherNameInput.getText().toString().trim();
        final String myName = myNameInput.getText().toString().trim().isEmpty() ? "Abhinand" : myNameInput.getText().toString().trim();
        final boolean useTiling = longScreenshotTileCheck.isChecked();
        final boolean enhanceImage = enhanceLowQualityCheck.isChecked();

        new Thread(() -> {
            TextRecognizer recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
            List<ChatMessage> allMsgs = new ArrayList<>();
            int senderCount = 0, receiverCount = 0, totalTilesProcessed = 0;

            // Only a suggestion in the question; screenshots can be years apart.
            String lastDate = "";

            try {
                for (int idx = 0; idx < imageUris.size(); idx++) {
                    Bitmap fullBitmap = loadFullResolutionBitmap(imageUris.get(idx));
                    if (fullBitmap == null) continue;

                    int imgW = fullBitmap.getWidth(), imgH = fullBitmap.getHeight();
                    long takenAt = takenAt(imageUris.get(idx));
                    String currentDate = "";
                    int topCutoff = (int) (imgH * 0.03f), bottomCutoff = (int) (imgH * 0.96f);

                    int tileHeight = (useTiling && imgH > imgW * 2.2f) ? (int) (imgW * 1.8f) : imgH;
                    int overlap = (useTiling && imgH > tileHeight) ? (int) (tileHeight * 0.16f) : 0;
                    int stepY = Math.max(1, tileHeight - overlap);
                    List<ChatMessage> here = new ArrayList<>();

                    for (int startY = 0; startY < imgH; startY += stepY) {
                        int h = Math.min(tileHeight, imgH - startY);
                        if (h < 40) break;

                        Bitmap tile = Bitmap.createBitmap(fullBitmap, 0, startY, imgW, h);
                        if (enhanceImage) {
                            Bitmap enhanced = enhanceForOcr(tile);
                            if (enhanced != tile) { tile.recycle(); tile = enhanced; }
                        }

                        float scaleFactor = (float) tile.getWidth() / (float) imgW;
                        Text visionText = Tasks.await(recognizer.process(InputImage.fromBitmap(tile, 0)));
                        totalTilesProcessed++;

                        List<Text.TextBlock> blocks = new ArrayList<>(visionText.getTextBlocks());
                        blocks.sort(Comparator.comparingInt(b -> b.getBoundingBox() != null ? b.getBoundingBox().top : 0));

                        for (Text.TextBlock block : blocks) {
                            Rect box = block.getBoundingBox();
                            if (box == null) continue;

                            int origTop = startY + Math.round(box.top / scaleFactor);
                            int origBottom = startY + Math.round(box.bottom / scaleFactor);
                            int origLeft = Math.round(box.left / scaleFactor);
                            int origRight = Math.round(box.right / scaleFactor);
                            if (origBottom < topCutoff || origTop > bottomCutoff) continue;

                            String rawText = block.getText().replace("\r", "").trim();
                            if (rawText.isEmpty()) continue;

                            String low = rawText.toLowerCase(Locale.US);
                            if (low.equals("message") || low.equals("type a message") || low.equals("text message") || low.equals("sms")) continue;

                            float centerX = (origLeft + origRight) / 2f;
                            float relCenter = centerX / (float) imgW;
                            float relLeft = origLeft / (float) imgW;
                            float relRight = origRight / (float) imgW;

                            boolean centred = relCenter > 0.35f && relCenter < 0.65f && relLeft > 0.15f && relRight < 0.85f;

                            String extractedTime = "";
                            Matcher tm = TIME_PATTERN.matcher(rawText);
                            // Only the last time is the bubble stamp; earlier ones are part of the message.
                            int from = -1, to = -1;
                            while (tm.find()) { from = tm.start(); to = tm.end(); }
                            if (from >= 0) {
                                extractedTime = rawText.substring(from, to);
                                rawText = (rawText.substring(0, from) + rawText.substring(to)).trim();
                            }

                            String asDate = ChatDates.parse(rawText.replaceAll("[\\s,\u2022\u00b7]+$", ""), takenAt);
                            if (asDate != null) {
                                currentDate = asDate;
                                if (centred || extractedTime.isEmpty()) continue;
                                rawText = "(blank message)";
                            }

                            String extractedMedia = "";
                            Matcher mm = MEDIA_PATTERN.matcher(rawText);
                            if (mm.find()) {
                                extractedMedia = mm.group(1);
                            }

                            if (rawText.isEmpty() && extractedMedia.isEmpty()) {
                                if (centred || extractedTime.isEmpty()) continue;
                                // A stamp on its own: it belongs to the bubble just above, else the bubble is blank.
                                ChatMessage up = here.isEmpty() ? null : here.get(here.size() - 1);
                                if (up != null && origTop - up.absoluteTopY < imgW / 4) {
                                    if (up.timeLabel.isEmpty()) up.timeLabel = extractedTime;
                                    continue;
                                }
                                rawText = "(blank message)";
                            }

                            // The overlap between tiles shows the same bubble twice.
                            boolean twice = false;
                            for (ChatMessage x : here) if (x.text.equals(rawText) && Math.abs(x.absoluteTopY - origTop) < 40) twice = true;
                            if (twice) continue;

                            String who;
                            if (relRight > 0.82f && relLeft > 0.22f) { who = myName; senderCount++; }
                            else if (relLeft < 0.22f && relRight < 0.84f) { who = otherName; receiverCount++; }
                            else {
                                who = relCenter >= 0.50f ? myName : otherName;
                                if (relCenter >= 0.50f) senderCount++; else receiverCount++;
                            }

                            ChatMessage msg = new ChatMessage();
                            msg.screenshotIndex = idx + 1;
                            msg.absoluteTopY = origTop;
                            msg.appType = appLabel.startsWith("Auto") ? "Chat Screenshot" : appLabel;
                            msg.dateLabel = currentDate;
                            msg.timeLabel = extractedTime;
                            msg.sender = who;
                            msg.text = rawText;
                            msg.media = extractedMedia;
                            here.add(msg);
                        }

                        tile.recycle();
                        if (startY + h >= imgH) break;
                    }
                    int undated = 0;
                    for (ChatMessage x : here) if (x.dateLabel.isEmpty()) undated++;
                    if (undated > 0) {
                        String picked = askDate(imageUris.get(idx), idx + 1, undated, here, lastDate, takenAt);
                        if (picked == null) {
                            here.removeIf(x -> x.dateLabel.isEmpty());
                        } else {
                            for (ChatMessage x : here) if (x.dateLabel.isEmpty()) x.dateLabel = picked;
                            if (currentDate.isEmpty()) currentDate = picked;
                        }
                    }
                    if (!currentDate.isEmpty()) lastDate = currentDate;
                    // Sorted once every late stamp has been attached.
                    for (ChatMessage x : here) x.sortTimestampMs = parseDateTimeToMillis(x.dateLabel, x.timeLabel);
                    allMsgs.addAll(here);
                    fullBitmap.recycle();
                }

                recognizer.close();
                allMsgs.sort((a, b) -> {
                    int tCmp = Long.compare(a.sortTimestampMs, b.sortTimestampMs);
                    if (tCmp != 0) return tCmp;
                    int sCmp = Integer.compare(a.screenshotIndex, b.screenshotIndex);
                    return sCmp != 0 ? sCmp : Integer.compare(a.absoluteTopY, b.absoluteTopY);
                });

                final int fSender = senderCount, fReceiver = receiverCount, fTiles = totalTilesProcessed;
                runOnUiThread(() -> {
                    parsedMessages.clear();
                    parsedMessages.addAll(allMsgs);
                    statusText.setText(String.format(Locale.US,
                            "Scan Complete!\n• Screenshots: %d (%d OCR tiles)\n• Messages: %d\n• %s: %d | %s: %d",
                            imageUris.size(), fTiles, allMsgs.size(), myName, fSender, otherName, fReceiver));
                    previewText.setText(allMsgs.isEmpty() ? "(No chat messages detected.)" : buildTxt());
                    previewText.setVisibility(View.VISIBLE);
                    pickImagesBtn.setEnabled(true);
                    exportBtn.setEnabled(!allMsgs.isEmpty());
                });
            } catch (Exception e) {
                recognizer.close();
                runOnUiThread(() -> { statusText.setText("OCR Error: " + e.getMessage()); pickImagesBtn.setEnabled(true); });
            }
        }).start();
    }

    private Bitmap loadFullResolutionBitmap(Uri uri) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            if (is != null) BitmapFactory.decodeStream(is, null, bounds);
        }
        int sampleSize = 1;
        while (bounds.outWidth / (sampleSize * 2) >= 1200) sampleSize *= 2;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sampleSize;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            return is != null ? BitmapFactory.decodeStream(is, null, opts) : null;
        }
    }

    private Bitmap enhanceForOcr(Bitmap src) {
        int targetW = src.getWidth(), targetH = src.getHeight();
        if (targetW < 1080) {
            float scale = Math.min(2.0f, 1280f / (float) targetW);
            targetW = Math.round(targetW * scale);
            targetH = Math.round(targetH * scale);
        }
        Bitmap out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        ColorMatrix gray = new ColorMatrix();
        gray.setSaturation(0f);
        float contrast = 1.35f, translate = (-.5f * contrast + .5f) * 255f;
        gray.postConcat(new ColorMatrix(new float[]{contrast,0,0,0,translate, 0,contrast,0,0,translate, 0,0,contrast,0,translate, 0,0,0,1,0}));
        paint.setColorFilter(new ColorMatrixColorFilter(gray));
        canvas.drawBitmap(src, null, new Rect(0, 0, targetW, targetH), paint);
        return out;
    }

    /** Waits for the date of messages that show none. Null means leave them out. */
    private String askDate(Uri uri, int number, int count, List<ChatMessage> here, String suggestion, long takenAt) throws InterruptedException {
        final String[] answer = {null};
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        final StringBuilder first = new StringBuilder();
        for (ChatMessage x : here) {
            if (x.dateLabel.isEmpty()) { first.append(x.timeLabel).append("  ").append(x.text); break; }
        }
        runOnUiThread(() -> {
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            android.widget.ImageView picture = new android.widget.ImageView(this);
            picture.setImageURI(uri);
            box.addView(picture, new LinearLayout.LayoutParams(-1, getResources().getDisplayMetrics().heightPixels / 3));
            EditText input = new EditText(this);
            input.setHint("dd/mm/yyyy");
            input.setText(suggestion);
            box.addView(input);
            android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                    .setTitle("Screenshot " + number + ": date of " + count + " message(s)")
                    .setMessage("First one: " + first)
                    .setView(box)
                    .setCancelable(false)
                    .setPositiveButton("Use date", null)
                    .setNegativeButton("Leave them out", (d, w) -> done.countDown())
                    .create();
            dialog.show();
            // Stays open until the date can be read.
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String date = ChatDates.parse(input.getText().toString(), takenAt);
                if (date == null) { input.setError("Type it as dd/mm/yyyy"); return; }
                answer[0] = date;
                dialog.dismiss();
                done.countDown();
            });
        });
        done.await();
        return answer[0];
    }

    private long takenAt(Uri uri) {
        try (android.database.Cursor c = getContentResolver().query(uri, new String[]{"last_modified"}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getLong(0) > 0) return c.getLong(0);
        } catch (Exception ignored) {}
        return System.currentTimeMillis();
    }

    private void exportParsedChat() {
        int fmt = formatSpinner.getSelectedItemPosition();
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        String fileName, mime, content;
        if (fmt == 0) { fileName = "Screenshot_Chat_" + stamp + ".txt"; mime = "text/plain"; content = buildTxt(); }
        else if (fmt == 1) { fileName = "Screenshot_Chat_" + stamp + ".csv"; mime = "text/csv"; content = buildCsv(); }
        else if (fmt == 2) { fileName = "Screenshot_Chat_" + stamp + ".xls"; mime = "application/vnd.ms-excel"; content = buildExcelXml(); }
        else { fileName = "Screenshot_Chat_" + stamp + ".json"; mime = "application/json"; content = buildJson(); }

        try {
            lastExportUri = saveToDownloads(fileName, mime, content.getBytes(StandardCharsets.UTF_8));
            shareBtn.setEnabled(true);
            statusText.setText("Exported to Downloads/" + fileName + " (" + parsedMessages.size() + " messages).");
        } catch (Exception e) { statusText.setText("Export failed: " + e.getMessage()); }
    }

    private String buildCsv() {
        StringBuilder sb = new StringBuilder("date,time,sender,message,media\n");
        for (ChatMessage m : parsedMessages) {
            sb.append(String.format(Locale.US, "\"%s\",\"%s\",\"%s\",\"%s\",\"%s\"\n",
                    csvEsc(formatDateDdMmYyyy(m.dateLabel)),
                    csvEsc(formatTimeAmPm(m.timeLabel)),
                    csvEsc(m.sender),
                    csvEsc(m.text),
                    csvEsc(m.media == null ? "" : m.media)));
        }
        return sb.toString();
    }

    private String buildExcelXml() {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\"?>\n<?mso-application progid=\"Excel.Sheet\"?>\n<Workbook xmlns=\"urn:schemas-microsoft-com:office:spreadsheet\" xmlns:ss=\"urn:schemas-microsoft-com:office:spreadsheet\">\n<Worksheet ss:Name=\"Screenshot Chat\"><Table>\n");
        xml.append(xmlRow("date", "time", "sender", "message", "media"));
        for (ChatMessage m : parsedMessages) {
            xml.append(xmlRow(formatDateDdMmYyyy(m.dateLabel), formatTimeAmPm(m.timeLabel), m.sender, m.text, m.media == null ? "" : m.media));
        }
        return xml.append("</Table></Worksheet>\n</Workbook>").toString();
    }

    private String buildJson() {
        StringBuilder sb = new StringBuilder("{\n  \"messages\": [\n");
        for (int i = 0; i < parsedMessages.size(); i++) {
            ChatMessage m = parsedMessages.get(i);
            sb.append("    {\"date\":\"").append(esc(formatDateDdMmYyyy(m.dateLabel)))
              .append("\",\"time\":\"").append(esc(formatTimeAmPm(m.timeLabel)))
              .append("\",\"sender\":\"").append(esc(m.sender))
              .append("\",\"message\":\"").append(esc(m.text))
              .append("\",\"media\":\"").append(esc(m.media == null ? "" : m.media))
              .append("\"}").append(i < parsedMessages.size() - 1 ? ",\n" : "\n");
        }
        return sb.append("  ]\n}").toString();
    }

    private String buildTxt() {
        StringBuilder sb = new StringBuilder();
        for (ChatMessage m : parsedMessages) {
            String d = formatDateDdMmYyyy(m.dateLabel);
            String t = formatTimeAmPm(m.timeLabel);
            String sender = m.sender == null ? "" : m.sender.trim();
            String media = m.media == null ? "" : m.media.trim();
            String msg = m.text == null ? "" : m.text.trim();

            if (!media.isEmpty()) {
                sb.append(String.format(Locale.US, "%s, %s - %s: %s (file attached)\n", d, t, sender, media));
                if (!msg.isEmpty() && !msg.equals(media)) sb.append(msg).append("\n");
            } else if (!msg.isEmpty()) {
                sb.append(String.format(Locale.US, "%s, %s - %s: %s\n", d, t, sender, msg));
            } else {
                sb.append(String.format(Locale.US, "%s, %s - %s: (blank message)\n", d, t, sender));
            }
        }
        return sb.toString();
    }

    private String formatDateDdMmYyyy(String raw) {
        return raw.isEmpty() ? "??/??/????" : raw;
    }

    private String formatTimeAmPm(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "12:00 am";
        String s = raw.trim().toLowerCase(Locale.US).replaceAll("\\s+", " ");
        String[] patterns = {"h:mm:ss a", "h:mm a", "HH:mm:ss", "HH:mm"};
        for (String p : patterns) {
            try {
                Date parsed = new SimpleDateFormat(p, Locale.US).parse(s);
                if (parsed != null) {
                    String outFmt = s.contains(":") && s.split(":").length == 3 ? "h:mm:ss a" : "h:mm a";
                    return new SimpleDateFormat(outFmt, Locale.US).format(parsed).toLowerCase(Locale.US);
                }
            } catch (Exception ignored) {}
        }
        return s;
    }

    private Uri saveToDownloads(String fileName, String mimeType, byte[] data) throws Exception {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver r = getContentResolver();
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
            v.put(MediaStore.MediaColumns.MIME_TYPE, mimeType);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            Uri uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri != null) try (OutputStream out = r.openOutputStream(uri)) { if (out != null) out.write(data); }
            return uri;
        } else {
            File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, fileName);
            try (FileOutputStream out = new FileOutputStream(f)) { out.write(data); }
            return Uri.fromFile(f);
        }
    }

    private String xmlRow(String... cells) {
        StringBuilder row = new StringBuilder("<Row>");
        for (String c : cells) row.append("<Cell><Data ss:Type=\"String\">").append(c == null ? "" : c.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")).append("</Data></Cell>");
        return row.append("</Row>\n").toString();
    }

    private String esc(String s) { return s == null ? "" : s.replace("\"", "'").replace("\n", " ").trim(); }
    private String csvEsc(String s) { return s == null ? "" : s.replace("\"", "\"\""); }

    private LinearLayout createCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(30, 26, 30, 26);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE); bg.setCornerRadius(18f); bg.setStroke(2, Color.parseColor("#E2E8F0"));
        card.setBackground(bg);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, 0, 0, 22);
        card.setLayoutParams(p);
        return card;
    }

    private TextView makeHeader(String text) {
        TextView tv = new TextView(this);
        tv.setText(text); tv.setTextSize(15f); tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Color.parseColor("#2B6CB0")); tv.setPadding(0, 0, 0, 10);
        return tv;
    }

    private TextView makeLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text); tv.setTextSize(13f); tv.setTextColor(Color.parseColor("#4A5568"));
        tv.setPadding(0, 10, 0, 4);
        return tv;
    }

    private long parseDateTimeToMillis(String rawDate, String rawTime) {
        String d = formatDateDdMmYyyy(rawDate);
        String t = formatTimeAmPm(rawTime);
        String combined = d + " " + t;
        String[] patterns = {"dd/MM/yyyy h:mm:ss a", "dd/MM/yyyy h:mm a"};
        for (String pat : patterns) {
            try {
                Date parsed = new SimpleDateFormat(pat, Locale.US).parse(combined);
                if (parsed != null) return parsed.getTime();
            } catch (Exception ignored) {}
        }
        return Long.MAX_VALUE;
    }
}
