package com.slashpromo.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.util.AtomicFile;
import android.util.Base64;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Comparator;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

public final class PersonalSpaceActivity extends Activity {
    static final String NOTES = "notes";
    static final String GALLERY = "gallery";
    private static final String VAULT = "private";
    private static final int PICK_PHOTO = 810;
    private static final int DEVICE_AUTH = 811;
    private static final int MAX_PHOTOS = 6;
    private static final int MAX_ITEM_BYTES = 5_000_000;
    private static final byte[] VAULT_MARKER = "Slashview private album v1".getBytes(StandardCharsets.UTF_8);
    private final SecureRandom random = new SecureRandom();
    private final java.util.concurrent.ExecutorService worker =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private LinearLayout body;
    private File root;
    private File currentFolder;
    private String mode;
    private String folderTitle;
    private byte[] vaultKey;
    private boolean vaultScreen;
    private boolean vaultPickerActive;
    private Uri pendingVaultPhoto;
    private File pendingVaultEntry;
    private AlertDialog passphraseDialog;
    private Editor editor;
    private Runnable back;
    private int generation;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScreenshotPolicy.protectPrivateWindow(this,getWindow());
        mode = NOTES.equals(getIntent().getStringExtra("section")) ? NOTES : GALLERY;
        root = new File(getNoBackupFilesDir(), "personal-space-v1");
        openHome();
    }

    private int dp(int size) {
        return Math.round(size * getResources().getDisplayMetrics().density);
    }

    private void screen(String title, Runnable parent) {
        generation++;
        editor = null;
        back = parent;
        ScrollView scroll = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        scroll.setBackgroundColor(0xfff6f8fc);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            body.setPadding(dp(18) + insets.getSystemWindowInsetLeft(),
                    dp(18) + insets.getSystemWindowInsetTop(),
                    dp(18) + insets.getSystemWindowInsetRight(),
                    dp(18) + insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(scroll);
        scroll.requestApplyInsets();
        button("Back", parent);
        TextView heading = text(title, 26);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
    }

    private TextView text(String value, int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(0xff142d58);
        view.setPadding(0, dp(8), 0, dp(8));
        body.addView(view);
        return view;
    }

    private Button button(String title, Runnable action) {
        Button button = new Button(this);
        button.setText(title);
        button.setAllCaps(false);
        button.setMinHeight(dp(48));
        button.setOnClickListener(view -> action.run());
        body.addView(button);
        return button;
    }

    private void openHome() {
        lockVault();
        if (NOTES.equals(mode)) {
            showFolder(new File(root, NOTES), "Personal notes", this::finish);
            return;
        }
        screen("Personal gallery", this::finish);
        button("Photos & quotes", () -> showFolder(new File(root, GALLERY), "Photos & quotes", this::openHome));
        button("Create album", this::createAlbum);
        button("Private album", this::authenticateDevice);
        File[] albums = new File(root, "albums").listFiles(File::isDirectory);
        if (albums == null) return;
        Arrays.sort(albums, Comparator.comparing(File::getName));
        for (File album : albums) {
            try {
                String name = new String(new AtomicFile(new File(album, "name")).readFully(),
                        StandardCharsets.UTF_8);
                button(name, () -> showFolder(album, name, this::openHome));
            } catch (IOException ignored) {
                // Incomplete album creation has no visible entry.
            }
        }
    }

    private void createAlbum() {
        EditText name = field("Album name", "", 80);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("New album").setView(name)
                .setNegativeButton("Cancel", null).setPositiveButton("Create", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String title = name.getText().toString().trim();
            if (title.isEmpty()) {
                name.setError("Enter an album name");
                return;
            }
            File album = new File(new File(root, "albums"), UUID.randomUUID().toString());
            try {
                write(new File(album, "name"), title.getBytes(StandardCharsets.UTF_8));
                dialog.dismiss();
                showFolder(album, title, this::openHome);
            } catch (IOException error) {
                notice("Album could not be saved.");
            }
        }));
        ScreenshotPolicy.protectPrivateWindow(this,dialog.getWindow());
        dialog.show();
    }

    private void showFolder(File folder, String title, Runnable parent) {
        currentFolder = folder;
        folderTitle = title;
        screen(title, parent);
        boolean notes = NOTES.equals(mode);
        button(notes ? "New note" : "Add photo or quote", () -> edit(null, new JSONObject(), null));
        File[] items = folder.listFiles((dir, name) -> name.matches("[a-f0-9-]{36}\\.entry"));
        if (items == null || items.length == 0) {
            text(notes ? "No personal notes yet." : "No photos or quotes yet.", 15);
            return;
        }
        Arrays.sort(items, Comparator.comparingLong(File::lastModified).reversed());
        if (vaultScreen) {
            for (int i = 0; i < items.length; i++) {
                File item = items[i];
                button("Private entry " + (i + 1), () -> openItem(item));
            }
        } else {
            for (File item : items) {
                try {
                    JSONObject entry = read(item);
                    String label = entry.optString("title");
                    button(label.isEmpty() ? "Untitled" : label, () -> openItem(item));
                } catch (Exception error) {
                    button("Unavailable entry", () -> notice("This entry could not be opened."));
                }
            }
        }
    }

    private void openItem(File file) {
        try {
            edit(file, read(file), null);
        } catch (Exception error) {
            notice("This entry could not be opened.");
        }
    }

    private void refreshFolder() {
        showFolder(currentFolder, folderTitle, NOTES.equals(mode) ? this::finish : this::openHome);
    }

    private EditText field(String hint, String value, int limit) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setText(value);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(limit)});
        return field;
    }

    private static final class Editor {
        File file;
        EditText title;
        EditText text;
        JSONArray photos;
        LinearLayout previews;
        boolean importing;
    }

    private void edit(File file, JSONObject entry, Uri initialPhoto) {
        screen(file == null ? "New entry" : "Edit entry", this::refreshFolder);
        Editor draft = new Editor();
        editor = draft;
        draft.file = file;
        draft.title = field("Title", entry.optString("title"), 150);
        draft.title.setSingleLine();
        body.addView(draft.title);
        draft.text = field(NOTES.equals(mode) ? "Write your note" : "Quote or caption",
                entry.optString("text"), 20000);
        draft.text.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        draft.text.setMinLines(4);
        if (vaultScreen) {
            draft.title.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
            draft.text.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        }
        body.addView(draft.text);
        draft.photos = entry.optJSONArray("photos");
        if (draft.photos == null) draft.photos = new JSONArray();
        draft.previews = new LinearLayout(this);
        draft.previews.setOrientation(LinearLayout.VERTICAL);
        body.addView(draft.previews);
        showPhotos(draft);
        button("Add photo", () -> pickPhoto(draft));
        button("Save", () -> save(draft));
        if (file != null) button("Delete entry", () -> new AlertDialog.Builder(this)
                .setTitle("Delete this entry?")
                .setNegativeButton("Cancel", null).setPositiveButton("Delete", (dialog, which) -> {
                    new AtomicFile(file).delete();
                    refreshFolder();
                }).show());
        if (initialPhoto != null) importPhoto(draft, initialPhoto);
    }

    private void showPhotos(Editor draft) {
        draft.previews.removeAllViews();
        for (int i = 0; i < draft.photos.length(); i++) {
            final int index = i;
            try {
                byte[] bytes = Base64.decode(draft.photos.getString(i), Base64.NO_WRAP);
                Bitmap image = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                if (image == null) continue;
                ImageView preview = new ImageView(this);
                preview.setContentDescription("Attached photo " + (i + 1));
                preview.setImageBitmap(image);
                preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
                draft.previews.addView(preview, new LinearLayout.LayoutParams(-1, dp(180)));
                Button remove = new Button(this);
                remove.setText("Remove photo " + (i + 1));
                remove.setOnClickListener(view -> {
                    draft.photos.remove(index);
                    showPhotos(draft);
                });
                draft.previews.addView(remove);
            } catch (Exception ignored) {
                // A corrupt attachment does not prevent opening the text.
            }
        }
    }

    private void pickPhoto(Editor draft) {
        if (draft.importing) return;
        if (draft.photos.length() >= MAX_PHOTOS) {
            notice("Up to six photos per entry.");
            return;
        }
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("image/*");
        if (vaultScreen) {
            try {
                if (draft.file != null || draft.title.length() > 0 || draft.text.length() > 0
                        || draft.photos.length() > 0)
                    draft.file = writeEntry(draft);
                pendingVaultEntry = draft.file;
            } catch (Exception error) {
                notice("Save the private entry before adding another photo.");
                return;
            }
        }
        vaultPickerActive = vaultScreen;
        try {
            startActivityForResult(picker, PICK_PHOTO);
        } catch (Exception unavailable) {
            vaultPickerActive = false;
            notice("Photo picker unavailable.");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == DEVICE_AUTH) {
            if (result == RESULT_OK) requestPassphrase();
            else clearPendingVaultPhoto();
        } else if (request == PICK_PHOTO) {
            boolean privatePhoto = vaultPickerActive;
            vaultPickerActive = false;
            Uri photo = result == RESULT_OK && data != null ? data.getData() : null;
            if (privatePhoto && photo != null) {
                pendingVaultPhoto = photo;
                authenticateDevice();
            } else if (privatePhoto) {
                pendingVaultEntry = null;
            } else if (photo != null && editor != null) {
                importPhoto(editor, photo);
            }
        }
    }

    private void importPhoto(Editor draft, Uri uri) {
        draft.importing = true;
        worker.execute(() -> {
            byte[] photo = null;
            try {
                photo = loadPhoto(uri);
            } catch (Exception ignored) {
                // The picker can return unsupported or unavailable images.
            }
            byte[] bytes = photo;
            runOnUiThread(() -> {
                if (isDestroyed() || editor != draft) return;
                draft.importing = false;
                if (bytes == null) {
                    notice("Photo could not be imported.");
                    return;
                }
                draft.photos.put(Base64.encodeToString(bytes, Base64.NO_WRAP));
                showPhotos(draft);
            });
        });
    }

    private byte[] loadPhoto(Uri uri) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(input, null, options);
        }
        if (options.outWidth <= 0 || options.outHeight <= 0) throw new IOException("Invalid photo");
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 1800)
            options.inSampleSize *= 2;
        Bitmap image;
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            image = BitmapFactory.decodeStream(input, null, options);
        }
        if (image == null) throw new IOException("Cannot decode photo");
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            if (!image.compress(Bitmap.CompressFormat.JPEG, 82, output) || output.size() > 550_000)
                throw new IOException("Photo exceeds attachment limit");
            return output.toByteArray();
        } finally {
            image.recycle();
        }
    }

    private void save(Editor draft) {
        if (draft.importing) {
            notice("Wait for the photo to finish importing.");
            return;
        }
        String title = draft.title.getText().toString().trim();
        String value = draft.text.getText().toString().trim();
        if (title.isEmpty() && value.isEmpty() && draft.photos.length() == 0) {
            draft.title.setError("Add a title, text or photo");
            return;
        }
        try {
            writeEntry(draft);
            refreshFolder();
        } catch (Exception error) {
            notice("Entry could not be saved.");
        }
    }

    private File writeEntry(Editor draft) throws Exception {
        JSONObject entry = new JSONObject().put("title", draft.title.getText().toString().trim())
                .put("text", draft.text.getText().toString().trim()).put("photos", draft.photos);
        byte[] bytes = entry.toString().getBytes(StandardCharsets.UTF_8);
        File file = draft.file == null
                ? new File(currentFolder, UUID.randomUUID() + ".entry") : draft.file;
        if (vaultScreen) bytes = crypt(Cipher.ENCRYPT_MODE, vaultKey, bytes, file.getName());
        write(file, bytes);
        return file;
    }

    private JSONObject read(File file) throws Exception {
        if (file.length() > MAX_ITEM_BYTES) throw new IOException("Entry exceeds size limit");
        byte[] bytes = new AtomicFile(file).readFully();
        if (vaultScreen) bytes = crypt(Cipher.DECRYPT_MODE, vaultKey, bytes, file.getName());
        return new JSONObject(new String(bytes, StandardCharsets.UTF_8));
    }

    private static void write(File file, byte[] bytes) throws IOException {
        if (bytes.length > MAX_ITEM_BYTES) throw new IOException("Entry exceeds size limit");
        File folder = file.getParentFile();
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Cannot create folder");
        AtomicFile atomic = new AtomicFile(file);
        FileOutputStream output = atomic.startWrite();
        try {
            output.write(bytes);
            atomic.finishWrite(output);
        } catch (IOException error) {
            atomic.failWrite(output);
            throw error;
        }
    }

    private void authenticateDevice() {
        if (Build.VERSION.SDK_INT < 26) {
            notice("Private album requires Android 8 or newer.");
            return;
        }
        KeyguardManager keyguard = getSystemService(KeyguardManager.class);
        Intent authentication = keyguard == null || !keyguard.isDeviceSecure() ? null
                : keyguard.createConfirmDeviceCredentialIntent("Unlock private album", "Confirm your device screen lock");
        if (authentication == null) {
            notice("Set a secure Android screen lock before using the private album.");
            return;
        }
        startActivityForResult(authentication, DEVICE_AUTH);
    }

    private void clearPendingVaultPhoto() {
        pendingVaultPhoto = null;
        pendingVaultEntry = null;
    }

    private void requestPassphrase() {
        File keyFile = new File(new File(root, VAULT), "access");
        boolean existing = keyFile.isFile();
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        EditText password = field("Album passphrase", "", 120);
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        fields.addView(password);
        EditText confirm = field("Confirm passphrase", "", 120);
        confirm.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        if (!existing) fields.addView(confirm);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(existing ? "Private album" : "Create private album")
                .setMessage(existing ? "Enter your separate album passphrase." :
                        "Use at least 12 characters. This passphrase cannot be recovered.")
                .setView(fields).setNegativeButton("Cancel", (box, which) -> clearPendingVaultPhoto())
                .setPositiveButton(existing ? "Unlock" : "Create", null).create();
        passphraseDialog = dialog;
        dialog.setOnCancelListener(box -> clearPendingVaultPhoto());
        dialog.setOnDismissListener(box -> {
            password.getText().clear();
            confirm.getText().clear();
            passphraseDialog = null;
        });
        dialog.setOnShowListener(box -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String value = password.getText().toString();
            if (value.length() < 12 || (!existing && !value.equals(confirm.getText().toString()))) {
                password.setError(existing ? "Enter the album passphrase" : "Use matching passphrases of at least 12 characters");
                return;
            }
            char[] chars = value.toCharArray();
            int request = generation;
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            worker.execute(() -> {
                byte[] key = null;
                try {
                    key = unlock(keyFile, chars, existing);
                } catch (Exception ignored) {
                    // Any failure keeps the album locked.
                } finally {
                    Arrays.fill(chars, '\0');
                }
                byte[] result = key;
                runOnUiThread(() -> {
                    if (isDestroyed() || !dialog.isShowing() || generation != request) {
                        if (result != null) Arrays.fill(result, (byte) 0);
                        dialog.dismiss();
                        return;
                    }
                    if (result == null) {
                        password.setError("Could not unlock the private album");
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                        return;
                    }
                    password.getText().clear();
                    confirm.getText().clear();
                    dialog.dismiss();
                    vaultKey = result;
                    vaultScreen = true;
                    showFolder(new File(root, VAULT), "Private album", this::openHome);
                    Uri photo = pendingVaultPhoto;
                    File entry = pendingVaultEntry;
                    clearPendingVaultPhoto();
                    if (photo != null) {
                        try {
                            edit(entry, entry == null ? new JSONObject() : read(entry), photo);
                        } catch (Exception error) {
                            notice("Private entry could not be reopened.");
                        }
                    }
                });
            });
        }));
        ScreenshotPolicy.protectPrivateWindow(this,dialog.getWindow());
        dialog.show();
    }

    private byte[] unlock(File file, char[] password, boolean existing) throws Exception {
        byte[] stored = existing ? new AtomicFile(file).readFully() : null;
        if (stored != null && stored.length != 16 + 12 + VAULT_MARKER.length + 16)
            throw new IOException("Invalid album access record");
        byte[] salt = stored == null ? new byte[16] : Arrays.copyOf(stored, 16);
        if (stored == null) random.nextBytes(salt);
        PBEKeySpec spec = new PBEKeySpec(password, salt, 600000, 256);
        byte[] key;
        try {
            key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
        try {
            if (stored == null) {
                if (file.isFile()) throw new IOException("Album already exists");
                byte[] verifier = crypt(Cipher.ENCRYPT_MODE, key, VAULT_MARKER, "access");
                byte[] record = Arrays.copyOf(salt, salt.length + verifier.length);
                System.arraycopy(verifier, 0, record, salt.length, verifier.length);
                write(file, record);
            } else if (!Arrays.equals(VAULT_MARKER, crypt(Cipher.DECRYPT_MODE, key,
                    Arrays.copyOfRange(stored, salt.length, stored.length), "access"))) {
                throw new IOException("Wrong passphrase");
            }
            return key;
        } catch (Exception error) {
            Arrays.fill(key, (byte) 0);
            throw error;
        }
    }

    private byte[] crypt(int mode, byte[] key, byte[] data, String name) throws Exception {
        if (key == null || (mode == Cipher.DECRYPT_MODE && data.length < 28))
            throw new IOException("Private album locked or entry damaged");
        byte[] nonce = new byte[12];
        if (mode == Cipher.ENCRYPT_MODE) random.nextBytes(nonce);
        else System.arraycopy(data, 0, nonce, 0, nonce.length);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        cipher.updateAAD(name.getBytes(StandardCharsets.UTF_8));
        if (mode == Cipher.DECRYPT_MODE) return cipher.doFinal(data, nonce.length, data.length - nonce.length);
        byte[] encrypted = cipher.doFinal(data);
        byte[] result = Arrays.copyOf(nonce, nonce.length + encrypted.length);
        System.arraycopy(encrypted, 0, result, nonce.length, encrypted.length);
        return result;
    }

    private void lockVault() {
        if (vaultKey != null) Arrays.fill(vaultKey, (byte) 0);
        vaultKey = null;
        vaultScreen = false;
    }

    private void notice(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    @Override public void onBackPressed() {
        if (back != null) back.run();
        else super.onBackPressed();
    }

    @Override protected void onStop() {
        if (vaultScreen) openHome();
        else if (GALLERY.equals(mode)) generation++;
        if (passphraseDialog != null) {
            passphraseDialog.dismiss();
            clearPendingVaultPhoto();
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        lockVault();
        worker.shutdownNow();
        super.onDestroy();
    }
}
