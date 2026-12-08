package dev.zeorez.historicalnations.client;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;
import org.slf4j.Logger;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Non-blocking, cross-platform native operating-system file selection dialog for party logo uploads.
 *
 * Uses LWJGL's bundled {@link TinyFileDialogs#tinyfd_openFileDialog} on a background daemon thread
 * so the Minecraft render thread never freezes, with a Windows STA OpenFileDialog fallback if
 * native tinyfd initialization fails on restricted setups.
 */
public final class NativeFilePicker {
    private static final Logger LOG = LogUtils.getLogger();
    private static final AtomicBoolean DIALOG_OPEN = new AtomicBoolean(false);

    /** Optional test override hook so automated client tests can verify selection & cancel deterministically. */
    private static volatile TestOverride testOverride = null;

    @FunctionalInterface
    public interface TestOverride {
        Path pick();
    }

    private NativeFilePicker() {}

    public static boolean isDialogOpen() {
        return DIALOG_OPEN.get();
    }

    public static void setTestOverride(TestOverride override) {
        testOverride = override;
    }

    /**
     * Opens a native OS image file picker off the render thread and marshals the result back onto
     * the Minecraft client thread. If the user cancels, {@code onCancel} is invoked safely on the client thread.
     */
    public static void openLogoFileDialogAsync(
            String dialogTitle,
            boolean allowPng,
            boolean allowJpeg,
            Consumer<Path> onSelected,
            Runnable onCancel
    ) {
        if (!DIALOG_OPEN.compareAndSet(false, true)) {
            return;
        }
        Thread worker = new Thread(() -> {
            Path chosen = null;
            try {
                TestOverride ov = testOverride;
                if (ov != null) {
                    chosen = ov.pick();
                } else {
                    chosen = invokeTinyFd(dialogTitle, allowPng, allowJpeg);
                }
            } catch (Throwable t) {
                LOG.warn("TinyFileDialogs failed ({}), attempting OS fallback picker", t.getMessage());
                try {
                    chosen = invokeWindowsFallback(dialogTitle, allowPng, allowJpeg);
                } catch (Throwable t2) {
                    LOG.warn("Fallback file dialog failed: {}", t2.getMessage());
                }
            } finally {
                DIALOG_OPEN.set(false);
            }

            final Path finalChosen = chosen;
            Minecraft.getInstance().execute(() -> {
                if (finalChosen != null && Files.isRegularFile(finalChosen)) {
                    if (onSelected != null) onSelected.accept(finalChosen);
                } else {
                    if (onCancel != null) onCancel.run();
                }
            });
        }, "HNC-PartyLogo-FilePicker");
        worker.setDaemon(true);
        worker.start();
    }

    private static Path invokeTinyFd(String title, boolean allowPng, boolean allowJpeg) {
        String safeTitle = (title == null || title.isBlank()) ? "Select Party Logo" : title;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer filters;
            String desc;
            if (allowPng && allowJpeg) {
                filters = stack.mallocPointer(3);
                filters.put(stack.UTF8("*.png"));
                filters.put(stack.UTF8("*.jpg"));
                filters.put(stack.UTF8("*.jpeg"));
                filters.flip();
                desc = "Image Files (*.png, *.jpg, *.jpeg)";
            } else if (allowPng) {
                filters = stack.mallocPointer(1);
                filters.put(stack.UTF8("*.png"));
                filters.flip();
                desc = "PNG Images (*.png)";
            } else {
                filters = stack.mallocPointer(2);
                filters.put(stack.UTF8("*.jpg"));
                filters.put(stack.UTF8("*.jpeg"));
                filters.flip();
                desc = "JPEG Images (*.jpg, *.jpeg)";
            }

            String rawPath = TinyFileDialogs.tinyfd_openFileDialog(safeTitle, null, filters, desc, false);
            if (rawPath == null || rawPath.isBlank()) {
                return null;
            }
            return Paths.get(rawPath.trim());
        }
    }

    private static Path invokeWindowsFallback(String title, boolean allowPng, boolean allowJpeg) throws Exception {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!os.contains("win")) return null;
        String filterSpec;
        if (allowPng && allowJpeg) filterSpec = "Image Files (*.png;*.jpg;*.jpeg)|*.png;*.jpg;*.jpeg";
        else if (allowPng) filterSpec = "PNG Images (*.png)|*.png";
        else filterSpec = "JPEG Images (*.jpg;*.jpeg)|*.jpg;*.jpeg";

        String safeTitle = (title == null ? "Select Party Logo" : title).replace("'", "");
        String psScript = "Add-Type -AssemblyName System.Windows.Forms; "
                + "$d = New-Object System.Windows.Forms.OpenFileDialog; "
                + "$d.Title = '" + safeTitle + "'; "
                + "$d.Filter = '" + filterSpec + "'; "
                + "$d.Multiselect = $false; "
                + "if ($d.ShowDialog() -eq [System.Windows.Forms.DialogResult]::OK) { [Console]::Out.WriteLine($d.FileName) }";
        Process proc = new ProcessBuilder("powershell.exe", "-NoProfile", "-Sta", "-Command", psScript)
                .redirectErrorStream(true)
                .start();
        String selected = null;
        try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty()) selected = trimmed;
            }
        }
        proc.waitFor();
        return (selected == null || selected.isEmpty()) ? null : Paths.get(selected);
    }
}
