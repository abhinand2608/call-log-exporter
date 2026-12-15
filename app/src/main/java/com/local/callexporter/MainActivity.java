package com.local.callexporter;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.CallLog;
import android.provider.MediaStore;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {
    private static final int PERM_CODE = 101;
    private TextView statusText;
    private Button exportBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(48, 56, 48, 48);

        exportBtn = new Button(this);
        exportBtn.setText("Export Call History (All + Meet/Duo CSV)");

        Button settingsBtn = new Button(this);
        settingsBtn.setText("Open App Info (To Allow Restricted Settings)");

        statusText = new TextView(this);
        statusText.setPadding(0, 36, 0, 0);
        statusText.setTextSize(15f);
        statusText.setText("Step 1: On Android 13+, tap 'Open App Info' -> tap 3 dots (top right) -> 'Allow restricted settings'.\n\nStep 2: Tap 'Export Call History' above.");

        layout.addView(exportBtn);
        layout.addView(settingsBtn);
        layout.addView(statusText);
        scroll.addView(layout);
        setContentView(scroll);

        exportBtn.setOnClickListener(v -> checkPermissionAndExport());
        settingsBtn.setOnClickListener(v -> {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.fromParts("package", getPackageName(), null));
            startActivity(intent);
        });
    }

    private void checkPermissionAndExport() {
        List<String> needed = new ArrayList<>();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.READ_CALL_LOG);
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.READ_CONTACTS);
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        }

        if (!needed.isEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toArray(new String[0]), PERM_CODE);
        } else {
            runExportInBackground();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERM_CODE && ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED) {
            runExportInBackground();
        } else {
            statusText.setText("Call Log permission was blocked.\n\nTap 'Open App Info' above -> tap the 3-dot menu in the top-right corner -> select 'Allow restricted settings', then try exporting again.");
        }
    }

    private void runExportInBackground() {
        exportBtn.setEnabled(false);
        statusText.setText("Reading call log database in background...");
        new Thread(this::exportLogs).start();
    }

    private void exportLogs() {
        StringBuilder allCsv = new StringBuilder("Name,Number,Type,Date_Time,Duration_Sec,App_Component,Account_ID,Number_Label,Features\n");
        StringBuilder meetCsv = new StringBuilder("Name,Number,Type,Date_Time,Duration_Sec,App_Component,Account_ID,Number_Label,Features\n");

        int totalCount = 0;
        int meetCount = 0;
        String oldestDate = "N/A";
        String newestDate = "N/A";
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());

        String[] projection = {
                CallLog.Calls.CACHED_NAME,
                CallLog.Calls.NUMBER,
                CallLog.Calls.TYPE,
                CallLog.Calls.DATE,
                CallLog.Calls.DURATION,
                CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME,
                CallLog.Calls.PHONE_ACCOUNT_ID,
                CallLog.Calls.CACHED_NUMBER_LABEL,
                CallLog.Calls.FEATURES
        };

        try (Cursor cursor = getContentResolver().query(
                CallLog.Calls.CONTENT_URI,
                projection,
                null,
                null,
                CallLog.Calls.DATE + " DESC"
        )) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    String name = clean(cursor.getString(0));
                    String number = clean(cursor.getString(1));
                    String type = mapType(cursor.getInt(2));
                    long dateMillis = cursor.getLong(3);
                    String dateStr = sdf.format(new Date(dateMillis));
                    String duration = String.valueOf(cursor.getLong(4));
                    String component = clean(cursor.getString(5));
                    String accountId = clean(cursor.getString(6));
                    String label = clean(cursor.getString(7));
                    int features = cursor.getInt(8);

                    if (totalCount == 0) newestDate = dateStr;
                    oldestDate = dateStr;

                    String row = String.format(Locale.US, "\"%s\",\"%s\",\"%s\",\"%s\",%s,\"%s\",\"%s\",\"%s\",%d\n",
                            name, number, type, dateStr, duration, component, accountId, label, features);
                    allCsv.append(row);
                    totalCount++;

                    String check = (name + " " + number + " " + component + " " + accountId + " " + label).toLowerCase(Locale.US);
                    boolean isVideoFeature = (features & CallLog.Calls.FEATURES_VIDEO) != 0;
                    if (check.contains("duo") || check.contains("meet") || check.contains("tachyon") || (isVideoFeature && !component.isEmpty())) {
                        meetCsv.append(row);
                        meetCount++;
                    }
                }
            }

            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            String allFileName = "All_Call_History_" + stamp + ".csv";
            String meetFileName = "Meet_Duo_History_" + stamp + ".csv";

            saveToDownloads(allFileName, allCsv.toString());
            saveToDownloads(meetFileName, meetCsv.toString());

            final String summary = "Export Complete!\n\n" +
                    "• Total calls saved: " + totalCount + "\n" +
                    "• Meet / Duo calls matched: " + meetCount + "\n" +
                    "• Date range: " + oldestDate + " to " + newestDate + "\n\n" +
                    "Saved in Downloads folder:\n1. " + meetFileName + "\n2. " + allFileName;

            runOnUiThread(() -> {
                statusText.setText(summary);
                exportBtn.setEnabled(true);
            });
        } catch (Exception e) {
            final String err = "Export failed: " + e.getMessage();
            runOnUiThread(() -> {
                statusText.setText(err);
                exportBtn.setEnabled(true);
            });
        }
    }

    private void saveToDownloads(String fileName, String content) throws Exception {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver resolver = getContentResolver();
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
            values.put(MediaStore.MediaColumns.MIME_TYPE, "text/csv");
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri != null) {
                try (OutputStream out = resolver.openOutputStream(uri)) {
                    if (out != null) out.write(content.getBytes(StandardCharsets.UTF_8));
                }
            }
        } else {
            File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (!downloadsDir.exists()) downloadsDir.mkdirs();
            File file = new File(downloadsDir, fileName);
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(content.getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    private String clean(String val) {
        return val == null ? "" : val.replace("\"", "'").replace("\n", " ").trim();
    }

    private String mapType(int type) {
        switch (type) {
            case CallLog.Calls.INCOMING_TYPE: return "Incoming";
            case CallLog.Calls.OUTGOING_TYPE: return "Outgoing";
            case CallLog.Calls.MISSED_TYPE: return "Missed";
            case CallLog.Calls.REJECTED_TYPE: return "Rejected";
            case CallLog.Calls.BLOCKED_TYPE: return "Blocked";
            default: return "Other (" + type + ")";
        }
    }
}
