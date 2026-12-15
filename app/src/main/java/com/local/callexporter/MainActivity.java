package com.local.callexporter;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.CallLog;
import android.provider.MediaStore;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {
    private static final int PERM_CODE = 101;
    private TextView statusText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(48, 64, 48, 48);

        Button exportBtn = new Button(this);
        exportBtn.setText("Export Call History (All + Meet/Duo CSV)");

        statusText = new TextView(this);
        statusText.setPadding(0, 32, 0, 0);
        statusText.setText("Ready. Tap above to export call logs to Downloads.");

        layout.addView(exportBtn);
        layout.addView(statusText);
        setContentView(layout);

        exportBtn.setOnClickListener(v -> checkPermissionAndExport());
    }

    private void checkPermissionAndExport() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_CONTACTS},
                    PERM_CODE);
        } else {
            exportLogs();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERM_CODE && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            exportLogs();
        } else {
            statusText.setText("Permission denied. Enable Restricted Settings in App Info first, then grant Call Log permission.");
        }
    }

    private void exportLogs() {
        statusText.setText("Reading call log database...");
        StringBuilder allCsv = new StringBuilder("Name,Number,Type,Date_Time,Duration_Sec,App_Account\n");
        StringBuilder meetCsv = new StringBuilder("Name,Number,Type,Date_Time,Duration_Sec,App_Account\n");

        int totalCount = 0;
        int meetCount = 0;
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());

        String[] projection = {
                CallLog.Calls.CACHED_NAME,
                CallLog.Calls.NUMBER,
                CallLog.Calls.TYPE,
                CallLog.Calls.DATE,
                CallLog.Calls.DURATION,
                CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME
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
                    String account = clean(cursor.getString(5));

                    String row = String.format(Locale.US, "\"%s\",\"%s\",\"%s\",\"%s\",%s,\"%s\"\n",
                            name, number, type, dateStr, duration, account);
                    allCsv.append(row);
                    totalCount++;

                    String check = (name + " " + number + " " + account).toLowerCase(Locale.US);
                    if (check.contains("duo") || check.contains("meet") || check.contains("tachyon")) {
                        meetCsv.append(row);
                        meetCount++;
                    }
                }
            }

            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            saveToDownloads("All_Call_History_" + stamp + ".csv", allCsv.toString());
            saveToDownloads("Meet_Duo_History_" + stamp + ".csv", meetCsv.toString());

            statusText.setText("Done!\n• Total calls exported: " + totalCount +
                    "\n• Meet/Duo calls filtered: " + meetCount +
                    "\n\nFiles saved in your phone's Downloads folder.");
        } catch (Exception e) {
            statusText.setText("Error: " + e.getMessage());
        }
    }

    private void saveToDownloads(String fileName, String content) throws Exception {
        ContentResolver resolver = getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, "text/csv");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        }
        Uri uri = resolver.insert(MediaStore.Files.getContentUri("external"), values);
        if (uri != null) {
            try (OutputStream out = resolver.openOutputStream(uri)) {
                if (out != null) {
                    out.write(content.getBytes(StandardCharsets.UTF_8));
                }
            }
        }
    }

    private String clean(String val) {
        return val == null ? "" : val.replace("\"", "'").trim();
    }

    private String mapType(int type) {
        switch (type) {
            case CallLog.Calls.INCOMING_TYPE: return "Incoming";
            case CallLog.Calls.OUTGOING_TYPE: return "Outgoing";
            case CallLog.Calls.MISSED_TYPE: return "Missed";
            case CallLog.Calls.REJECTED_TYPE: return "Rejected";
            default: return "Other (" + type + ")";
        }
    }
}
