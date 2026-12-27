package com.gmail.sikambr.alib;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;

import java.io.File;
import java.util.*;

// TODO Сделать на заголовке кнопку назад (на уровень выше)
public class FolderDialogFragment extends CustomDialogFragment {

    private static final String SAVED_FOLDER = "folderDialog:folder";

    private static final String PARENT_FOLDER = "..";
    private static final String ROOT_FOLDER = File.separator;

    private final List<String> subfolderList = new ArrayList<String>();
    private ArrayAdapter<String> subfolderAdapter;

    private boolean fullScreenFlag = false;

    public FolderDialogFragment() {
        setArguments(new Bundle());
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
    }

    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {

        AlertDialog.Builder builder = new AlertDialog.Builder(getActivity());

        // Buttons
        builder.setPositiveButton(android.R.string.ok, this);
        builder.setNegativeButton(android.R.string.cancel, this);

        // List
        subfolderAdapter =
                new ArrayAdapter<String>(getActivity(), android.R.layout.select_dialog_item,
                        android.R.id.text1, subfolderList);

        builder.setSingleChoiceItems(subfolderAdapter, -1, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface dialog, int item) {
                ListView listView = ((AlertDialog) dialog).getListView();
                String folder = listView.getAdapter().getItem(item).toString();
                if (PARENT_FOLDER.equals(folder)) {
                    folder = new File(getActiveFolder()).getParent();
                    if (TextUtils.isEmpty(folder)) {
                        folder = ROOT_FOLDER;
                    }
                } else {
                    folder = new File(getActiveFolder(), folder).getPath();
                }
                setActiveFolder(folder);
                updateFolders((Dialog) dialog);
                // если не делать, то переходя из /mnt в /mnt/sdcard верхняя позиция будет далеко не
                // первая
                if (subfolderList.size() > 0)
                    listView.setSelection(0);
            }
        });

        Dialog dialog = builder.create();
        updateFolders(dialog);

        return dialog;
    }

    @Override
    public void onStart() {
        super.onStart();
        setFullScreen();
    }

    private void setFullScreen() {

        if (fullScreenFlag)
            return;
        fullScreenFlag = true;

        Dialog dialog = getDialog();
        if (!(dialog instanceof AlertDialog))
            return;
        View view = ((AlertDialog) dialog).getListView();
        if (view == null)
            return;
        ViewParent parent = view.getParent();

        while (parent instanceof LinearLayout) {
            view = (View) parent;
            // setLayoutParams
            ViewGroup.LayoutParams params = view.getLayoutParams();
            if (params != null) {
                params.height = ViewGroup.LayoutParams.MATCH_PARENT;
            } else {
                params =
                        new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT);
            }
            view.setLayoutParams(params);
            parent = view.getParent();
        }

        setDialogWindowFullScreen();

    }

    private void updateFolders(Dialog dialog) {

        if (dialog == null)
            throw new NullPointerException("dialog is null");

        String folder = getActiveFolder();

        if (TextUtils.isEmpty(folder)) {
            folder = getDefaultFolder(dialog);
        } else {
            File f = new File(folder);
            if (!f.exists() || !f.isDirectory()) {
                folder = getDefaultFolder(dialog);
            }
        }
        folder = FileUtils.getCanonicalFolder(folder);

        setActiveFolder(folder);
        dialog.setTitle(folder);

        List<String> list = subfolderList;
        if (list == null)
            return;
        list.clear();
        try {
            File folderFile = new File(folder);
            for (File file : folderFile.listFiles()) {
                if (file.isDirectory()) {
                    list.add(file.getName());
                }
            }
        } catch (Exception e) {
        }

        Collections.sort(list, String.CASE_INSENSITIVE_ORDER);

        if (!isRootFolder(folder)) {
            list.add(0, PARENT_FOLDER);
        } else if (list.size() == 0) {
            for (String dir : FileUtils.getRootDirs(dialog.getContext())) {
                list.add(dir);
            }
        }

        subfolderAdapter.notifyDataSetChanged();
    }

    public boolean isRootFolder(String folder) {
        return ROOT_FOLDER.equals(folder);
    }

    public String getDefaultFolder(Dialog dialog) {
        return FileUtils.getExternalRootDir(dialog.getContext());
    }

    // Folder
    public String getActiveFolder() {
        return getArguments().getString(SAVED_FOLDER);
    }

    public void setActiveFolder(String value) {
        getArguments().putString(SAVED_FOLDER, value);
    }

}
