package com.omrade.alarmin.database;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.omrade.alarmin.CustomActivity;
import com.omrade.alarmin.R;
import com.omrade.alarmin.RouterActivity;
import com.omrade.alarmin.database.DatabaseSnapshots.WorkingCopy;

/** Classic storage screen. Both shells use the same validated working copies. */
public class DatabaseActivity extends CustomActivity {
    private static final int EXPORT = 600;
    private static final int IMPORT = 601;
    private static final int FOLDER = 602;
    private boolean busy;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.database);
        displayHomeAsUp(0);
        refresh();
    }

    private void refresh() {
        String active = DatabaseSnapshots.activeName(this);
        TextView current = findViewById(R.id.database_current_folder_summary);
        current.setText(DatabaseSnapshots.canExport(active) ? R.string.by_default : R.string.db_recovery);
        ((TextView)findViewById(R.id.database_current_version_summary))
                .setText(Integer.toString(DatabaseManager.DATABASE_VERSION));
        LinearLayout alternatives = findViewById(R.id.db_copies);
        alternatives.removeAllViews();
        View save = findViewById(R.id.db_export);
        save.setEnabled(!busy && DatabaseSnapshots.canExport(active));
        save.setOnClickListener(v -> choose(EXPORT));
        findViewById(R.id.db_import).setOnClickListener(v -> choose(IMPORT));
        findViewById(R.id.db_folder).setOnClickListener(v -> choose(FOLDER));
        findViewById(R.id.db_progress).setVisibility(busy ? View.VISIBLE : View.GONE);
        if (!DatabaseManager.DATABASE_NAME.equals(active)) {
            Button button = new Button(this);
            button.setText(R.string.db_default);
            button.setOnClickListener(v -> confirm("", getString(R.string.by_default)));
            alternatives.addView(button);
        }
        for (WorkingCopy copy : DatabaseSnapshots.workingCopies(this)) {
            Button button = new Button(this);
            if (active.equals(copy.folder + "/" + DatabaseManager.DATABASE_NAME)) {
                current.setText(copy.label);
                if (!copy.external) continue;
                button.setText(R.string.db_publish);
                button.setOnClickListener(v -> execute(() -> {
                    DatabaseSnapshots.saveWorkingCopyToFolder(this, active, copy.folder);
                    return () -> message(R.string.db_verified);
                }));
            } else {
                button.setText(getString(R.string.db_choose, copy.label));
                button.setOnClickListener(v -> confirm(copy.folder, copy.label));
            }
            alternatives.addView(button);
        }
    }

    private void choose(int request) {
        if (busy) return;
        Intent picker;
        if (request == FOLDER) picker = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        else {
            picker = new Intent(request == EXPORT ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(request == EXPORT ? "application/vnd.sqlite3" : "*/*");
            if (request == EXPORT) picker.putExtra(Intent.EXTRA_TITLE, "alarmin-backup.db");
        }
        try {
            startActivityForResult(picker, request);
        } catch (ActivityNotFoundException | SecurityException error) {
            message(R.string.db_failure);
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri document = data.getData();
        String active = DatabaseSnapshots.activeName(this);
        if (request == EXPORT) execute(() -> {
            DatabaseSnapshots.exportToDocument(this, active, document);
            return () -> message(R.string.db_verified);
        });
        if (request == IMPORT) execute(() -> {
            String folder = DatabaseSnapshots.prepareDocument(this, document);
            return () -> prepared(folder);
        });
        if (request == FOLDER) execute(() -> {
            DatabaseSnapshots.FolderChoice choice = DatabaseSnapshots.inspectFolder(this, document);
            if (choice.exists) {
                String folder = DatabaseSnapshots.prepareFolder(this, document, false, null);
                return () -> prepared(folder);
            }
            if (!choice.writable) throw new java.io.IOException("No writable folder");
            return () -> {
                AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle(choice.label)
                        .setMessage(R.string.db_new_folder)
                        .setPositiveButton(R.string.db_empty, (d, w) -> create(document, null))
                        .setNegativeButton(android.R.string.cancel, null);
                if (DatabaseSnapshots.canExport(active))
                    dialog.setNeutralButton(R.string.db_clone, (d, w) -> create(document, active));
                dialog.show();
            };
        });
    }

    private void create(Uri tree, String source) {
        execute(() -> {
            String folder = DatabaseSnapshots.prepareFolder(this, tree, true, source);
            return () -> prepared(folder);
        });
    }

    private void prepared(String folder) {
        for (WorkingCopy copy : DatabaseSnapshots.workingCopies(this)) {
            if (folder.equals(copy.folder)) {
                confirm(folder, copy.label);
                return;
            }
        }
        message(R.string.db_failure);
    }

    private void confirm(String folder, String label) {
        if (busy) return;
        new AlertDialog.Builder(this).setTitle(label)
                .setMessage(R.string.db_confirm).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> execute(() -> {
                    DatabaseSnapshots.validateWorkingDatabase(this, !folder.isEmpty(), folder);
                    return () -> {
                        try {
                            DatabaseSnapshots.selectWorkingDatabase(this, !folder.isEmpty(), folder);
                            startActivity(RouterActivity.intent(this, 0)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                            finish();
                        } catch (java.io.IOException | RuntimeException error) {
                            message(R.string.db_failure);
                        }
                    };
                })).show();
    }

    private interface Operation { Runnable run() throws Exception; }

    private void execute(Operation action) {
        if (busy) return;
        busy = true;
        refresh();
        new Thread(() -> {
            try {
                Runnable onSuccess = action.run();
                runOnUiThread(() -> complete(onSuccess));
            } catch (Exception failure) {
                runOnUiThread(() -> complete(() -> message(R.string.db_failure)));
            }
        }, "Alarmin-snapshot").start();
    }

    private void complete(Runnable next) {
        if (isFinishing() || isDestroyed()) return;
        busy = false;
        refresh();
        next.run();
    }

    private void message(int message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
