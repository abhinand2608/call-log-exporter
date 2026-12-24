package com.local.callexporter;

import android.Manifest;
import android.app.Activity;
import android.app.DatePickerDialog;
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
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.provider.Settings;
import android.provider.Telephony;
import android.text.InputType;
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
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends AppCompatActivity {
    private static final int PERM_CODE = 101;

    private Button startDateBtn, endDateBtn, exportBtn, shareBtn;
    private EditText contactFilterInput;
    private Spinner filterModeSpinner, formatSpinner, scopeSpinner;
    private CheckBox includeSummaryCheck;
    private TextView statusText;

    private long startMillis = 0L;
    private long endMillis = 0L;
    private Uri lastExportedUri = null;
    private String lastSummaryText = "";

    private ActivityResultLauncher<Intent> contactPickerLauncher;

    private static class RecordItem {
        String category; // "Call" or "SMS"
        String name, number, direction, mediaMode, dateOnly, timeOnly, durationFormatted, appSource, messageBody;
        long durationSec, timestampMs;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        contactPickerLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                        Uri contactUri = result.getData().getData();
                        if (contactUri != null) {
                            appendSelectedContactNumber(contactUri);
                        }
                    }
                }
        );

        ScrollView scroll = new ScrollView(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(44, 48, 44, 48);

        // 1. Date Range Controls
        TextView rangeLabel = makeLabel("1. Date Range Filter (Optional):");
        LinearLayout dateRow = new LinearLayout(this);
        dateRow.setOrientation(LinearLayout.HORIZONTAL);

        startDateBtn = new Button(this);
        startDateBtn.setText("From: All Time");
        startDateBtn.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        endDateBtn = new Button(this);
        endDateBtn.setText("To: Today");
        endDateBtn.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button clearDatesBtn = new Button(this);
        clearDatesBtn.setText("Reset");

        dateRow.addView(startDateBtn);
        dateRow.addView(endDateBtn);
        dateRow.addView(clearDatesBtn);

        // 2. Multi-Number / Contact Filter + Pick Contacts Button
        TextView contactLabel = makeLabel("2. Filter Specific Users / Numbers (Comma-separated):");
        filterModeSpinner = new Spinner(this);
        filterModeSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{
                        "Include ONLY these numbers / names",
                        "Exclude (filter out) these numbers / names"
                }));

        LinearLayout pickerRow = new LinearLayout(this);
        pickerRow.setOrientation(LinearLayout.HORIZONTAL);

        Button pickContactBtn = new Button(this);
        pickContactBtn.setText("+ Pick Contacts");
        pickContactBtn.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f));

        Button clearFilterBtn = new Button(this);
        clearFilterBtn.setText("Clear Box");
        clearFilterBtn.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        pickerRow.addView(pickContactBtn);
        pickerRow.addView(clearFilterBtn);

        contactFilterInput = new EditText(this);
        contactFilterInput.setHint("Tap '+ Pick Contacts' or type e.g. +919876543210, Rahul (blank = all)");
        contactFilterInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        contactFilterInput.setMinLines(2);

        // 3. Data Scope Selector (Calls + SMS)
        TextView scopeLabel = makeLabel("3. What to Export:");
        scopeSpinner = new Spinner(this);
        scopeSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{
                        "SMS Messages Only",
                        "Google Meet / Duo Calls Only",
                        "All Device Call Logs (Cellular + Meet/Duo)",
                        "Combined: All Calls + SMS Messages"
                }));

        // 4. File Format Selector
        TextView formatLabel = makeLabel("4. Export File Format:");
        formatSpinner = new Spinner(this);
        formatSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{
                        "Excel Workbook (.xls - Summary + Records Tabs)",
                        "CSV Spreadsheet (.csv)",
                        "JSON Data (.json)",
                        "Readable Chat & Call Report (.txt)"
                }));

        includeSummaryCheck = new CheckBox(this);
        includeSummaryCheck.setText("Include Overall Summary block in export");
        includeSummaryCheck.setChecked(true);

        // 5. Action Buttons
        exportBtn = new Button(this);
        exportBtn.setText("Generate & Save Export to Downloads");

        shareBtn = new Button(this);
        shareBtn.setText("Share Last Export (WhatsApp / Drive / Email)");
        shareBtn.setEnabled(false);

        Button ocrReaderBtn = new Button(this);
        ocrReaderBtn.setText("Open Screenshot OCR Reader (SMS / Telegram)");
        ocrReaderBtn.setAllCaps(false);
        ocrReaderBtn.setBackgroundColor(android.graphics.Color.parseColor("#553C9A"));
        ocrReaderBtn.setTextColor(android.graphics.Color.WHITE);
        layout.addView(ocrReaderBtn);
        ocrReaderBtn.setOnClickListener(v -> startActivity(new Intent(this, ScreenshotOcrActivity.class)));

        Button settingsBtn = new Button(this);
        settingsBtn.setText("Open App Info (Enable Restricted Settings)");

        statusText = new TextView(this);
        statusText.setPadding(0, 32, 0, 0);
        statusText.setTextSize(14.5f);
        statusText.setText("Pick a contact or enter numbers above, select 'SMS Messages Only' (or Calls), and tap Generate.");

        layout.addView(rangeLabel);
        layout.addView(dateRow);
        layout.addView(contactLabel);
        layout.addView(filterModeSpinner);
        layout.addView(pickerRow);
        layout.addView(contactFilterInput);
        layout.addView(scopeLabel);
        layout.addView(scopeSpinner);
        layout.addView(formatLabel);
        layout.addView(formatSpinner);
        layout.addView(includeSummaryCheck);
        layout.addView(exportBtn);
        layout.addView(shareBtn);
        layout.addView(settingsBtn);
        layout.addView(statusText);

        scroll.addView(layout);
        setContentView(scroll);

        // Listeners
        startDateBtn.setOnClickListener(v -> pickDate(true));
        endDateBtn.setOnClickListener(v -> pickDate(false));
        clearDatesBtn.setOnClickListener(v -> {
            startMillis = 0L;
            endMillis = 0L;
            startDateBtn.setText("From: All Time");
            endDateBtn.setText("To: Today");
        });

        pickContactBtn.setOnClickListener(v -> {
            Intent pickIntent = new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI);
            contactPickerLauncher.launch(pickIntent);
        });

        clearFilterBtn.setOnClickListener(v -> contactFilterInput.setText(""));
        exportBtn.setOnClickListener(v -> checkPermissionAndExport());

        shareBtn.setOnClickListener(v -> {
            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            if (lastExportedUri != null) {
                shareIntent.setType("*/*");
                shareIntent.putExtra(Intent.EXTRA_STREAM, lastExportedUri);
                shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } else {
                shareIntent.setType("text/plain");
            }
            shareIntent.putExtra(Intent.EXTRA_TEXT, lastSummaryText);
            startActivity(Intent.createChooser(shareIntent, "Share Exported History"));
        });

        settingsBtn.setOnClickListener(v -> {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.fromParts("package", getPackageName(), null));
            startActivity(intent);
        });
    }

    private void appendSelectedContactNumber(Uri contactUri) {
        String[] projection = {
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
        };
        try (Cursor cursor = getContentResolver().query(contactUri, projection, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                String rawNumber = cursor.getString(0);
                String displayName = cursor.getString(1);
                if (rawNumber != null && !rawNumber.trim().isEmpty()) {
                    String cleanNumber = rawNumber.replaceAll("[\\s\\-()]", "").trim();
                    String existing = contactFilterInput.getText().toString().trim();
                    if (existing.isEmpty()) {
                        contactFilterInput.setText(cleanNumber);
                    } else if (!existing.contains(cleanNumber)) {
                        String sep = existing.endsWith(",") ? " " : ", ";
                        contactFilterInput.setText(existing + sep + cleanNumber);
                    }
                    contactFilterInput.setSelection(contactFilterInput.getText().length());
                    statusText.setText("Added " + (displayName != null ? displayName : "contact") + " (" + cleanNumber + ") to filter.");
                }
            }
        } catch (Exception e) {
            statusText.setText("Could not read picked contact: " + e.getMessage());
        }
    }

    private TextView makeLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setPadding(0, 20, 0, 6);
        tv.setTextSize(14f);
        return tv;
    }

    private void pickDate(boolean isStart) {
        Calendar cal = Calendar.getInstance();
        new DatePickerDialog(this, (view, year, month, dayOfMonth) -> {
            Calendar chosen = Calendar.getInstance();
            if (isStart) {
                chosen.set(year, month, dayOfMonth, 0, 0, 0);
                chosen.set(Calendar.MILLISECOND, 0);
                startMillis = chosen.getTimeInMillis();
                startDateBtn.setText(String.format(Locale.US, "From: %04d-%02d-%02d", year, month + 1, dayOfMonth));
            } else {
                chosen.set(year, month, dayOfMonth, 23, 59, 59);
                chosen.set(Calendar.MILLISECOND, 999);
                endMillis = chosen.getTimeInMillis();
                endDateBtn.setText(String.format(Locale.US, "To: %04d-%02d-%02d", year, month + 1, dayOfMonth));
            }
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show();
    }

    private void checkPermissionAndExport() {
        List<String> needed = new ArrayList<>();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.READ_CALL_LOG);
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.READ_SMS);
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
        boolean hasSms = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED;
        boolean hasCalls = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED;
        if (requestCode == PERM_CODE && (hasSms || hasCalls)) {
            runExportInBackground();
        } else {
            statusText.setText("Permission denied. Tap 'Open App Info' -> 3 dots (top right) -> 'Allow restricted settings', then retry.");
        }
    }

    private void runExportInBackground() {
        exportBtn.setEnabled(false);
        statusText.setText("Reading device records and building export...");
        final int scopeIdx = scopeSpinner.getSelectedItemPosition(); // 0=SMS, 1=Meet/Duo, 2=All Calls, 3=Combined
        final boolean excludeMode = filterModeSpinner.getSelectedItemPosition() == 1;
        final int formatIdx = formatSpinner.getSelectedItemPosition();
        final boolean addSummary = includeSummaryCheck.isChecked();
        final List<String> filterTokens = parseFilterTokens(contactFilterInput.getText().toString());

        new Thread(() -> processExport(scopeIdx, excludeMode, formatIdx, addSummary, filterTokens)).start();
    }

    private List<String> parseFilterTokens(String rawInput) {
        List<String> tokens = new ArrayList<>();
        if (rawInput == null || rawInput.trim().isEmpty()) return tokens;
        String[] parts = rawInput.split("[,\\n]+");
        for (String p : parts) {
            String trimmed = p.trim().toLowerCase(Locale.US);
            if (!trimmed.isEmpty()) tokens.add(trimmed);
        }
        return tokens;
    }

    private String normalizeDigits(String input) {
        if (input == null) return "";
        String digits = input.replaceAll("[^0-9]", "");
        return digits.length() > 10 ? digits.substring(digits.length() - 10) : digits;
    }

    private boolean matchesAnyFilter(String name, String number, List<String> tokens) {
        String lowerName = name.toLowerCase(Locale.US);
        String lowerNum = number.toLowerCase(Locale.US);
        String normCallDigits = normalizeDigits(number);

        for (String token : tokens) {
            if (!lowerName.isEmpty() && lowerName.contains(token)) return true;
            if (!lowerNum.isEmpty() && lowerNum.contains(token)) return true;

            String normTokenDigits = normalizeDigits(token);
            if (normTokenDigits.length() >= 7 && !normCallDigits.isEmpty() && normCallDigits.contains(normTokenDigits)) {
                return true;
            }
        }
        return false;
    }

    private Map<String, String> buildContactMap() {
        Map<String, String> map = new HashMap<>();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return map;
        }
        String[] proj = {ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME};
        try (Cursor c = getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, proj, null, null, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    String num = c.getString(0);
                    String name = c.getString(1);
                    if (num != null && name != null) {
                        String norm = normalizeDigits(num);
                        if (!norm.isEmpty()) map.put(norm, clean(name));
                    }
                }
            }
        } catch (Exception ignored) {}
        return map;
    }

    private void processExport(int scopeIdx, boolean excludeMode, int formatIdx, boolean addSummary, List<String> filterTokens) {
        List<RecordItem> records = new ArrayList<>();
        SimpleDateFormat dateFmt = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
        SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());

        boolean wantSms = (scopeIdx == 0 || scopeIdx == 3);
        boolean wantCalls = (scopeIdx == 1 || scopeIdx == 2 || scopeIdx == 3);
        boolean meetOnly = (scopeIdx == 1);

        int callCount = 0, smsCount = 0, smsReceived = 0, smsSent = 0;
        int incomingCalls = 0, outgoingCalls = 0, missedCalls = 0, videoCalls = 0, audioCalls = 0;
        long totalDurationSec = 0L;

        Map<String, String> contactLookup = buildContactMap();

        StringBuilder selection = new StringBuilder("1=1");
        List<String> args = new ArrayList<>();
        if (startMillis > 0L) {
            selection.append(" AND date >= ?");
            args.add(String.valueOf(startMillis));
        }
        if (endMillis > 0L) {
            selection.append(" AND date <= ?");
            args.add(String.valueOf(endMillis));
        }
        String[] selArgs = args.toArray(new String[0]);

        try {
            // 1. Read SMS Messages
            if (wantSms && ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED) {
                String[] smsProj = {
                        Telephony.Sms.ADDRESS,
                        Telephony.Sms.BODY,
                        Telephony.Sms.DATE,
                        Telephony.Sms.TYPE
                };
                try (Cursor cursor = getContentResolver().query(
                        Telephony.Sms.CONTENT_URI, smsProj, selection.toString(), selArgs, "date DESC")) {
                    if (cursor != null) {
                        while (cursor.moveToNext()) {
                            String address = clean(cursor.getString(0));
                            String body = clean(cursor.getString(1));
                            long dateMs = cursor.getLong(2);
                            int smsType = cursor.getInt(3);

                            String resolvedName = contactLookup.getOrDefault(normalizeDigits(address), "");
                            if (!filterTokens.isEmpty()) {
                                boolean matched = matchesAnyFilter(resolvedName, address, filterTokens);
                                if (excludeMode && matched) continue;
                                if (!excludeMode && !matched) continue;
                            }

                            RecordItem item = new RecordItem();
                            item.category = "SMS";
                            item.name = resolvedName.isEmpty() ? address : resolvedName;
                            item.number = address;
                            item.direction = mapSmsType(smsType);
                            item.mediaMode = "Text";
                            Date d = new Date(dateMs);
                            item.dateOnly = dateFmt.format(d);
                            item.timeOnly = timeFmt.format(d);
                            item.durationSec = 0;
                            item.durationFormatted = "-";
                            item.appSource = "SMS";
                            item.messageBody = body;
                            item.timestampMs = dateMs;
                            records.add(item);

                            smsCount++;
                            if (smsType == Telephony.Sms.MESSAGE_TYPE_INBOX) smsReceived++;
                            else if (smsType == Telephony.Sms.MESSAGE_TYPE_SENT) smsSent++;
                        }
                    }
                }
            }

            // 2. Read Call Logs
            if (wantCalls && ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED) {
                String[] callProj = {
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
                        CallLog.Calls.CONTENT_URI, callProj, selection.toString(), selArgs, "date DESC")) {
                    if (cursor != null) {
                        while (cursor.moveToNext()) {
                            String name = clean(cursor.getString(0));
                            String number = clean(cursor.getString(1));
                            if (name.isEmpty()) {
                                name = contactLookup.getOrDefault(normalizeDigits(number), "");
                            }
                            int rawType = cursor.getInt(2);
                            long dateMs = cursor.getLong(3);
                            long durSec = cursor.getLong(4);
                            String component = clean(cursor.getString(5));
                            String accountId = clean(cursor.getString(6));
                            String label = clean(cursor.getString(7));
                            int features = cursor.getInt(8);

                            String combined = (name + " " + number + " " + component + " " + accountId + " " + label).toLowerCase(Locale.US);
                            boolean isVideo = (features & CallLog.Calls.FEATURES_VIDEO) != 0 || combined.contains("video");
                            boolean isMeetOrDuo = combined.contains("duo") || combined.contains("meet") || combined.contains("tachyon") || (isVideo && !component.isEmpty());

                            if (meetOnly && !isMeetOrDuo) continue;

                            if (!filterTokens.isEmpty()) {
                                boolean matched = matchesAnyFilter(name, number, filterTokens);
                                if (excludeMode && matched) continue;
                                if (!excludeMode && !matched) continue;
                            }

                            RecordItem item = new RecordItem();
                            item.category = "Call";
                            item.name = name.isEmpty() ? "Unknown" : name;
                            item.number = number;
                            item.direction = mapCallType(rawType);
                            item.mediaMode = isVideo ? "Video" : "Audio";
                            Date d = new Date(dateMs);
                            item.dateOnly = dateFmt.format(d);
                            item.timeOnly = timeFmt.format(d);
                            item.durationSec = durSec;
                            item.durationFormatted = formatDuration(durSec);
                            item.appSource = isMeetOrDuo ? "Google Meet / Duo" : (component.isEmpty() ? "Phone / Cellular" : component);
                            item.messageBody = "";
                            item.timestampMs = dateMs;
                            records.add(item);

                            callCount++;
                            if (rawType == CallLog.Calls.INCOMING_TYPE) incomingCalls++;
                            else if (rawType == CallLog.Calls.OUTGOING_TYPE) outgoingCalls++;
                            else if (rawType == CallLog.Calls.MISSED_TYPE || rawType == CallLog.Calls.REJECTED_TYPE) missedCalls++;

                            if (isVideo) videoCalls++;
                            else audioCalls++;
                            totalDurationSec += durSec;
                        }
                    }
                }
            }

            // Sort newest first across combined list
            records.sort((a, b) -> Long.compare(b.timestampMs, a.timestampMs));

            String rangeText = records.isEmpty() ? "No matching records" :
                    records.get(records.size() - 1).dateOnly + " to " + records.get(0).dateOnly;
            String filterSummary = filterTokens.isEmpty() ? "None (All contacts)" :
                    (excludeMode ? "Excluded (" : "Included Only (") + filterTokens.size() + " rules): " + String.join(", ", filterTokens);

            StringBuilder sbSum = new StringBuilder("=== EXPORT HISTORY SUMMARY ===\n");
            sbSum.append("User/Number Filter: ").append(filterSummary).append("\n");
            sbSum.append("Date Range Covered: ").append(rangeText).append("\n");
            if (wantSms) {
                sbSum.append("Total SMS Messages: ").append(smsCount)
                     .append(" (Received: ").append(smsReceived).append(" | Sent: ").append(smsSent).append(")\n");
            }
            if (wantCalls) {
                sbSum.append("Total Calls: ").append(callCount)
                     .append(" (Video: ").append(videoCalls).append(" | Audio: ").append(audioCalls).append(")\n");
                sbSum.append("Call Breakdown: Incoming ").append(incomingCalls)
                     .append(" | Outgoing ").append(outgoingCalls).append(" | Missed ").append(missedCalls).append("\n");
                sbSum.append("Total Talk Duration: ").append(formatDuration(totalDurationSec))
                     .append(" (").append(totalDurationSec).append(" sec)\n");
            }
            String summaryBlock = sbSum.toString();

            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            String prefix = scopeIdx == 0 ? "SMS_History_" : (scopeIdx == 1 ? "Meet_Duo_" : (scopeIdx == 2 ? "Call_History_" : "Calls_And_SMS_"));
            String fileName, mimeType, payload;

            if (formatIdx == 0) {
                fileName = prefix + stamp + ".xls";
                mimeType = "application/vnd.ms-excel";
                payload = buildExcelXml(records, addSummary, smsCount, smsReceived, smsSent, callCount, videoCalls, audioCalls, totalDurationSec, rangeText, filterSummary);
            } else if (formatIdx == 1) {
                fileName = prefix + stamp + ".csv";
                mimeType = "text/csv";
                payload = buildCsv(records, summaryBlock, addSummary);
            } else if (formatIdx == 2) {
                fileName = prefix + stamp + ".json";
                mimeType = "application/json";
                payload = buildJson(records, smsCount, callCount, totalDurationSec, rangeText, filterSummary);
            } else {
                fileName = prefix + stamp + ".txt";
                mimeType = "text/plain";
                payload = buildTextReport(records, summaryBlock);
            }

            Uri savedUri = saveToDownloads(fileName, mimeType, payload);
            lastExportedUri = savedUri;
            lastSummaryText = summaryBlock;

            final String uiReport = summaryBlock + "\nSaved to Downloads:\n" + fileName;
            runOnUiThread(() -> {
                statusText.setText(uiReport);
                exportBtn.setEnabled(true);
                shareBtn.setEnabled(true);
            });
        } catch (Exception e) {
            final String err = "Export Error: " + e.getMessage();
            runOnUiThread(() -> {
                statusText.setText(err);
                exportBtn.setEnabled(true);
            });
        }
    }

    private String buildCsv(List<RecordItem> records, String summary, boolean addSummary) {
        StringBuilder sb = new StringBuilder();
        if (addSummary) {
            for (String line : summary.split("\n")) sb.append("# ").append(line).append("\n");
            sb.append("\n");
        }
        sb.append("Record_Type,Name,Number,Direction,Mode,Date,Time,Duration_HHMMSS,Source,SMS_Message_Body\n");
        for (RecordItem r : records) {
            sb.append(String.format(Locale.US, "\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\"\n",
                    r.category, r.name, r.number, r.direction, r.mediaMode, r.dateOnly, r.timeOnly, r.durationFormatted, r.appSource, r.messageBody));
        }
        return sb.toString();
    }

    private String buildExcelXml(List<RecordItem> records, boolean addSummary, int smsCount, int smsRec, int smsSent,
                                 int callCount, int video, int audio, long durSec, String range, String filterSummary) {
        StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\"?>\n<?mso-application progid=\"Excel.Sheet\"?>\n")
           .append("<Workbook xmlns=\"urn:schemas-microsoft-com:office:spreadsheet\" xmlns:ss=\"urn:schemas-microsoft-com:office:spreadsheet\">\n");

        if (addSummary) {
            xml.append("<Worksheet ss:Name=\"Overall Summary\"><Table>\n")
               .append(xmlRow("Metric", "Value"))
               .append(xmlRow("Date Range", range))
               .append(xmlRow("User / Number Filter", filterSummary))
               .append(xmlRow("Total SMS Messages", smsCount + " (Received: " + smsRec + ", Sent: " + smsSent + ")"))
               .append(xmlRow("Total Calls", callCount + " (Video: " + video + ", Audio: " + audio + ")"))
               .append(xmlRow("Total Call Duration", formatDuration(durSec) + " (" + durSec + " sec)"))
               .append("</Table></Worksheet>\n");
        }

        xml.append("<Worksheet ss:Name=\"Records\"><Table>\n")
           .append(xmlRow("Record Type", "Name", "Number", "Direction", "Mode", "Date", "Time", "Duration", "Source", "SMS Message Body"));
        for (RecordItem r : records) {
            xml.append(xmlRow(r.category, r.name, r.number, r.direction, r.mediaMode, r.dateOnly, r.timeOnly, r.durationFormatted, r.appSource, r.messageBody));
        }
        xml.append("</Table></Worksheet>\n</Workbook>");
        return xml.toString();
    }

    private String xmlRow(String... cells) {
        StringBuilder row = new StringBuilder("<Row>");
        for (String c : cells) {
            String escaped = c == null ? "" : c.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
            row.append("<Cell><Data ss:Type=\"String\">").append(escaped).append("</Data></Cell>");
        }
        row.append("</Row>\n");
        return row.toString();
    }

    private String buildJson(List<RecordItem> records, int smsCount, int callCount, long durSec, String range, String filterSummary) {
        StringBuilder sb = new StringBuilder("{\n  \"summary\": {\n");
        sb.append("    \"date_range\": \"").append(range).append("\",\n");
        sb.append("    \"filter\": \"").append(clean(filterSummary)).append("\",\n");
        sb.append("    \"total_sms\": ").append(smsCount).append(",\n");
        sb.append("    \"total_calls\": ").append(callCount).append(",\n");
        sb.append("    \"total_duration_formatted\": \"").append(formatDuration(durSec)).append("\"\n  },\n  \"records\": [\n");
        for (int i = 0; i < records.size(); i++) {
            RecordItem r = records.get(i);
            sb.append("    {")
              .append("\"type\":\"").append(r.category).append("\",")
              .append("\"name\":\"").append(r.name).append("\",")
              .append("\"number\":\"").append(r.number).append("\",")
              .append("\"direction\":\"").append(r.direction).append("\",")
              .append("\"date\":\"").append(r.dateOnly).append("\",")
              .append("\"time\":\"").append(r.timeOnly).append("\",")
              .append("\"duration\":\"").append(r.durationFormatted).append("\",")
              .append("\"message\":\"").append(r.messageBody).append("\"}")
              .append(i < records.size() - 1 ? ",\n" : "\n");
        }
        sb.append("  ]\n}");
        return sb.toString();
    }

    private String buildTextReport(List<RecordItem> records, String summary) {
        StringBuilder sb = new StringBuilder(summary).append("\n=== DETAILED RECORDS ===\n");
        for (RecordItem r : records) {
            if ("SMS".equals(r.category)) {
                sb.append(String.format(Locale.US, "[SMS] %s %s | %-8s | %s (%s): %s\n",
                        r.dateOnly, r.timeOnly, r.direction, r.name, r.number, r.messageBody));
            } else {
                sb.append(String.format(Locale.US, "[CALL] %s %s | %-5s | %-8s | %s (%s) | Duration: %s | %s\n",
                        r.dateOnly, r.timeOnly, r.mediaMode, r.direction, r.name, r.number, r.durationFormatted, r.appSource));
            }
        }
        return sb.toString();
    }

    private Uri saveToDownloads(String fileName, String mimeType, String content) throws Exception {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver resolver = getContentResolver();
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
            values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri != null) {
                try (OutputStream out = resolver.openOutputStream(uri)) {
                    if (out != null) out.write(content.getBytes(StandardCharsets.UTF_8));
                }
            }
            return uri;
        } else {
            File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (!downloadsDir.exists()) downloadsDir.mkdirs();
            File file = new File(downloadsDir, fileName);
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(content.getBytes(StandardCharsets.UTF_8));
            }
            return Uri.fromFile(file);
        }
    }

    private String formatDuration(long totalSeconds) {
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long secs = totalSeconds % 60;
        return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, secs);
    }

    private String clean(String val) {
        return val == null ? "" : val.replace("\"", "'").replace("\r", " ").replace("\n", " ").trim();
    }

    private String mapCallType(int type) {
        switch (type) {
            case CallLog.Calls.INCOMING_TYPE: return "Incoming";
            case CallLog.Calls.OUTGOING_TYPE: return "Outgoing";
            case CallLog.Calls.MISSED_TYPE: return "Missed";
            case CallLog.Calls.REJECTED_TYPE: return "Rejected";
            case CallLog.Calls.BLOCKED_TYPE: return "Blocked";
            default: return "Other (" + type + ")";
        }
    }

    private String mapSmsType(int type) {
        switch (type) {
            case Telephony.Sms.MESSAGE_TYPE_INBOX: return "Received";
            case Telephony.Sms.MESSAGE_TYPE_SENT: return "Sent";
            case Telephony.Sms.MESSAGE_TYPE_DRAFT: return "Draft";
            case Telephony.Sms.MESSAGE_TYPE_OUTBOX: return "Outbox";
            default: return "Other (" + type + ")";
        }
    }
}
