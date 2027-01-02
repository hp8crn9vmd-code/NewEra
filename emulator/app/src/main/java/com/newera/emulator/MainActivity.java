package com.newera.emulator;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.media.MediaPlayer;
import android.net.wifi.WifiManager;
import androidx.core.content.ContextCompat;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;
import com.newera.emulator.iccoa.HeadUnit;
import com.newera.emulator.iccoa.Pairing;

import java.io.IOException;
import java.io.File;
import java.io.ByteArrayOutputStream;
import android.util.AtomicFile;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity implements TextureView.SurfaceTextureListener {
    private static final int BACKGROUND = 0xff0b1420;
    private static final int PANEL = 0xff172637;
    private static final int SECONDARY = 0xffa8bbcb;
    private static final int ACCENT = 0xff68e2d4;
    private static final String USB_PERMISSION = "com.newera.emulator.USB_PERMISSION";
    private static final int REQUEST_MIC = 34;
    private static final int REQUEST_REGISTRATION = 35;
    private static final int REQUEST_NEARBY = 36;
    private static final String[] AUTH_VERSIONS = {"", "", "2.1", "3.0", "3.1", "4.0", "4.1"};
    private static final int[] RATES = {30, 24, 25, 60};
    private static final String[] TOUCH_PROFILES = {"LEGACY_DUAL", "LEGACY_SINGLE", "ACTION3_MULTI"};
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService sessions = Executors.newSingleThreadExecutor();
    private final ExecutorService media = Executors.newSingleThreadExecutor();
    private final ExecutorService discovery = Executors.newSingleThreadExecutor();
    private final ExecutorService stopping = Executors.newSingleThreadExecutor();
    private final List<String> history = new ArrayList<>();
    private final Set<String> seenUsb = new HashSet<>();
    private volatile boolean alive = true;
    private volatile int generation;
    private volatile PyObject receiver;
    private volatile UsbPort activeUsb;
    private volatile SessionSink activeSink;
    private volatile boolean microphoneAllowed;
    private int microphoneRequestGeneration;
    private Button voiceButton, keyboardButton;
    private SharedPreferences preferences;
    private UsbManager usbManager;
    private UsbDevice permissionDevice;
    private int permissionGeneration;
    private boolean permissionPending;
    private TextureView projection;
    private Surface surface;
    private MediaPlayer demo;
    private FrameLayout screen;
    private LinearLayout content;
    private boolean fullscreen;
    private TextView status;
    private TextView detail;
    private TextView pairing;
    private volatile HeadUnit carLink;
    private Pairing carLinkPairing;
    private CarLinkRadio carLinkRadio;
    /** The phone listens to the driver over CarLink. */
    private boolean carLinkListens;
    private String accessoryProtocol;
    private TextView route;
    private TextView track;
    private ImageView routeIcon;
    private ImageView cover;
    private Button disconnect;
    private boolean connected;
    private boolean negotiated;
    private String liveProtocol = "carlife";
    private Button resetButton, homeButton, backButton;
    private boolean acceptedGesture;
    private int touchMode;
    private final int[] legacyContact = {-1, -1};
    private boolean busy;
    private int width = 1280;
    private int height = 720;
    private int frameRate = 30;

    private final BroadcastReceiver usbPermission = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (!USB_PERMISSION.equals(intent.getAction()) || !permissionPending) return;
            UsbDevice granted;
            if (Build.VERSION.SDK_INT >= 33) granted = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice.class);
            else granted = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
            if (permissionDevice == null || !permissionDevice.equals(granted)) return;
            permissionPending = false;
            permissionDevice = null;
            if (permissionGeneration != generation || !alive) return;
            if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) && usbManager.hasPermission(granted)) {
                openUsb(granted, permissionGeneration);
            } else {
                finishSession(permissionGeneration, getString(R.string.usb_denied));
            }
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        preferences = getSharedPreferences("emulator", MODE_PRIVATE);
        if (!preferences.contains("local_cuid")) {
            preferences.edit().putString("local_cuid", java.util.UUID.randomUUID().toString()).apply();
        }
        if (!preferences.contains("sizes")) {
            SharedPreferences.Editor edit = preferences.edit().putInt("sizes", ScreenProfile.PRESETS.length);
            if (preferences.getInt("screen_profile", 0) == ScreenProfile.CUSTOM_BEFORE) edit.putInt("screen_profile", ScreenProfile.CUSTOM);
            edit.apply();
        }
        usbManager = getSystemService(UsbManager.class);
        ContextCompat.registerReceiver(this, usbPermission, new IntentFilter(USB_PERMISSION),
                ContextCompat.RECEIVER_NOT_EXPORTED);
        buildUi();
    }

    private void buildUi() {
        LinearLayout root = column();
        content = root;
        root.setBackgroundColor(BACKGROUND);
        int padding = dp(14);
        root.setPadding(padding, padding, padding, padding);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            WindowInsets current = insets;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = current.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(padding + bars.left, padding + bars.top, padding + bars.right, padding + bars.bottom);
            } else {
                view.setPadding(padding + current.getSystemWindowInsetLeft(), padding + current.getSystemWindowInsetTop(),
                        padding + current.getSystemWindowInsetRight(), padding + current.getSystemWindowInsetBottom());
            }
            return insets;
        });
        TextView title = text(getString(R.string.app_name), 25, Color.WHITE);
        title.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        root.addView(title);

        LinearLayout connections = row();
        connections.addView(button(R.string.connect_wifi, () -> selectProtocol(R.string.connect_wifi, protocol -> {
            if (protocol.equals("iccoa")) beginCarLinkWifi();
            else showWifi();
        })));
        connections.addView(button(R.string.connect_usb, () -> selectProtocol(R.string.connect_usb, this::selectUsb)));
        connections.addView(button(R.string.demo, this::startDemo));
        connections.addView(button(R.string.settings, this::settings));
        root.addView(scroller(connections));

        screen = new FrameLayout(this);
        screen.setBackgroundColor(Color.BLACK);
        projection = new TextureView(this);
        projection.setSurfaceTextureListener(this);
        projection.setOnTouchListener((view, motion) -> touch(motion));
        projection.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        screen.addView(projection, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        screen.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> fitProjection());
        root.addView(screen, new LinearLayout.LayoutParams(-1, 0, 1f));

        status = text(getString(R.string.waiting), 15, ACCENT);
        status.setPadding(0, dp(8), 0, dp(2));
        root.addView(status);
        detail = text("", 12, SECONDARY);
        root.addView(detail);
        pairing = text("", 26, Color.WHITE);
        root.addView(pairing);

        LinearLayout cluster = row();
        cluster.setGravity(Gravity.CENTER_VERTICAL);
        routeIcon = icon(cluster);
        route = text("", 14, Color.WHITE);
        cluster.addView(route, new LinearLayout.LayoutParams(0, -2, 1));
        cover = icon(cluster);
        track = text("", 14, SECONDARY);
        cluster.addView(track, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(cluster);

        LinearLayout actions = row();
        homeButton = button(R.string.home, () -> key(1, HeadUnit.KEY_HOME));
        backButton = button(R.string.back, () -> key(14, HeadUnit.KEY_BACK));
        resetButton = button(R.string.reset, this::refreshVideo);
        actions.addView(homeButton);
        actions.addView(backButton);
        actions.addView(resetButton);
        voiceButton = button(R.string.voice, this::toggleVoice);
        keyboardButton = button(R.string.usb_keyboard, this::keyboard);
        actions.addView(voiceButton);
        actions.addView(keyboardButton);
        refreshControls();
        disconnect = button(R.string.disconnect, () -> disconnect(true));
        disconnect.setEnabled(false);
        actions.addView(disconnect);
        actions.addView(button(R.string.full_screen, () -> setFullscreen(!fullscreen)));
        actions.addView(button(R.string.diagnostics, this::showDiagnostics));
        root.addView(scroller(actions));
        setContentView(root);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private HorizontalScrollView scroller(LinearLayout child) {
        HorizontalScrollView result = new HorizontalScrollView(this);
        result.setHorizontalScrollBarEnabled(false);
        result.addView(child);
        return result;
    }

    private TextView text(String value, int size, int color) {
        TextView result = new TextView(this);
        result.setText(value);
        result.setTextSize(size);
        result.setTextColor(color);
        return result;
    }

    private Button button(int label, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setMinHeight(dp(48));
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(PANEL));
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private ImageView icon(LinearLayout parent) {
        ImageView view = new ImageView(this);
        view.setVisibility(View.GONE);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        parent.addView(view, new LinearLayout.LayoutParams(dp(36), dp(36)));
        return view;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void fitProjection() {
        int availableWidth = screen.getWidth();
        int availableHeight = screen.getHeight();
        if (availableWidth <= 0 || availableHeight <= 0) return;
        int rotation = preferences.getInt("rotation", 0) * 90;
        projection.setRotation(rotation);
        ScreenProfile.Size layout = ScreenProfile.layout(width, height, availableWidth, availableHeight,
                rotation, preferences.getBoolean("fill", false));
        int w = layout.width(), h = layout.height();
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) projection.getLayoutParams();
        if (params.width != w || params.height != h) {
            params.width = w;
            params.height = h;
            projection.setLayoutParams(params);
        }
    }

    private void setFullscreen(boolean enabled) {
        fullscreen = enabled;
        for (int i = 0; i < content.getChildCount(); i++) {
            View child = content.getChildAt(i);
            if (child != screen) child.setVisibility(enabled ? View.GONE : View.VISIBLE);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            android.view.WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                if (enabled) controller.hide(WindowInsets.Type.systemBars());
                else controller.show(WindowInsets.Type.systemBars());
            }
        } else {
            int flags = View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
            content.setSystemUiVisibility(enabled ? flags : 0);
        }
        content.requestApplyInsets();
    }

    @Override public void onBackPressed() {
        if (fullscreen) setFullscreen(false);
        else super.onBackPressed();
    }

    private void selectProtocol(int title, java.util.function.Consumer<String> chosen) {
        String[] ids = {"carlife", "iccoa"};
        new AlertDialog.Builder(this).setTitle(title)
                .setItems(new String[]{protocolName(ids[0]), protocolName(ids[1])}, (dialog, i) -> chosen.accept(ids[i]))
                .setNegativeButton(R.string.cancel, null).show();
    }

    private static String protocolName(String protocol) {
        return protocol.equals("iccoa") ? "ICCOA CarLink" : "CarLife";
    }

    private void showWifi() {
        LinearLayout form = column();
        form.setPadding(dp(22), dp(4), dp(22), 0);
        form.addView(text(getString(R.string.wifi_help), 14, SECONDARY));
        EditText host = new EditText(this);
        host.setSingleLine();
        host.setHint(R.string.ip_address);
        host.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        host.setText(preferences.getString("host", ""));
        form.addView(host);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.connect_wifi)
                .setView(form).setNegativeButton(R.string.cancel, null)
                .setNeutralButton(R.string.discover, null).setPositiveButton(R.string.connect, null).create();
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String address = host.getText().toString().trim();
                if (address.isEmpty() || address.length() > 253 || !address.matches("[A-Za-z0-9.:%_-]+")) {
                    host.setError(getString(R.string.ip_address));
                    return;
                }
                preferences.edit().putString("host", address).apply();
                dialog.dismiss();
                beginWifi(address);
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> findPhones(dialog, host));
        });
        dialog.show();
    }

    private void findPhones(AlertDialog dialog, EditText host) {
        Button find = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        find.setEnabled(false);
        find.setText(R.string.searching);
        discovery.execute(() -> {
            String[] addresses = new String[0];
            WifiManager wifi = getApplicationContext().getSystemService(WifiManager.class);
            WifiManager.MulticastLock lock = wifi == null ? null : wifi.createMulticastLock("NewEra Emulator");
            try {
                if (lock != null) lock.acquire();
                addresses = python("android_receiver").callAttr("nearby_phones").toJava(String[].class);
            } catch (RuntimeException ignored) {
                // Manual IP remains available if broadcasts or the discovery port are unavailable.
            } finally {
                if (lock != null && lock.isHeld()) lock.release();
            }
            String[] result = addresses;
            main.post(() -> {
                if (!alive || !dialog.isShowing()) return;
                find.setEnabled(true);
                find.setText(R.string.discover);
                if (result.length == 0) host.setError(getString(R.string.no_phones));
                else if (result.length == 1) host.setText(result[0]);
                else new AlertDialog.Builder(this).setTitle(R.string.ip_address)
                        .setItems(result, (choices, i) -> host.setText(result[i])).show();
            });
        });
    }

    private void selectUsb(String protocol) {
        if (permissionPending) return;
        List<UsbDevice> devices = new ArrayList<>(usbManager.getDeviceList().values());
        devices.sort(Comparator.comparing((UsbDevice device) -> !UsbPort.isAccessory(device))
                .thenComparing(UsbDevice::getDeviceName));
        if (devices.isEmpty()) {
            new AlertDialog.Builder(this).setTitle(R.string.connect_usb)
                    .setMessage(R.string.no_usb).setPositiveButton(R.string.done, null).show();
            return;
        }
        String[] labels = devices.stream().map(device -> {
            String name = device.getProductName() == null ? getString(R.string.usb_device) : device.getProductName();
            return String.format(java.util.Locale.ROOT, "%s  ·  %04x:%04x", name, device.getVendorId(), device.getProductId());
        }).toArray(String[]::new);
        new AlertDialog.Builder(this).setTitle(R.string.usb_title)
                .setItems(labels, (dialog, index) -> {
                    int token = begin("USB AOA", protocol);
                    if (token >= 0) requestUsb(devices.get(index), token);
                }).setNegativeButton(R.string.cancel, null).show();
    }

    private void requestUsb(UsbDevice device, int token) {
        if (usbManager.hasPermission(device)) {
            openUsb(device, token);
            return;
        }
        permissionPending = true;
        permissionDevice = device;
        permissionGeneration = token;
        Intent result = new Intent(USB_PERMISSION).setPackage(getPackageName());
        PendingIntent callback = PendingIntent.getBroadcast(this, token, result, PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_ONE_SHOT);
        try {
            usbManager.requestPermission(device, callback);
        } catch (RuntimeException failure) {
            permissionPending = false;
            permissionDevice = null;
            finishSession(token, errorText(failure));
        }
    }

    private void openUsb(UsbDevice device, int token) {
        if (token != generation) return;
        if (UsbPort.isAccessory(device)) {
            if (accessoryProtocol != null && !accessoryProtocol.equals(liveProtocol)) {
                // The phone keeps the identity it was given until the cable is unplugged.
                finishSession(token, getString(R.string.usb_unplug_first));
                return;
            }
            Launch settings = launchSettings();
            sessions.execute(() -> {
                if (!active(token)) return;
                try {
                    UsbPort port = UsbPort.open(usbManager, device);
                    try {
                        if (!active(token)) return;
                        activeUsb = port;
                        if (settings.protocol().equals("iccoa")) runCarLink(token, settings, port);
                        else runReceiver(token, settings, "run_usb", port);
                    } finally {
                        if (activeUsb == port) activeUsb = null;
                        port.close();
                    }
                } catch (IOException | RuntimeException error) {
                    main.post(() -> finishSession(token, errorText(error)));
                }
            });
        } else {
            seenUsb.clear();
            seenUsb.addAll(usbManager.getDeviceList().keySet());
            String bus = UsbPort.physicalPort(device);
            String settingsProtocol = liveProtocol;
            setStatus(getString(R.string.usb_wait));
            sessions.execute(() -> {
                if (!active(token)) return;
                try {
                    UsbPort.startAccessory(usbManager, device, settingsProtocol.equals("iccoa")
                            ? new String[]{HeadUnit.MANUFACTURER, HeadUnit.MODEL, HeadUnit.DESCRIPTION, HeadUnit.VERSION,
                                    HeadUnit.WEBSITE, carLinkPairing().accessorySerial(HeadUnit.NAME)}
                            : UsbPort.CARLIFE);
                    main.post(() -> accessoryProtocol = settingsProtocol);
                    main.post(() -> findAccessory(token, bus, device.getDeviceName(), android.os.SystemClock.elapsedRealtime() + 9000));
                } catch (IOException | RuntimeException error) {
                    main.post(() -> finishSession(token, errorText(error)));
                }
            });
        }
    }

    private void findAccessory(int token, String bus, String original, long deadline) {
        if (!active(token)) return;
        var devices = usbManager.getDeviceList();
        List<UsbDevice> matches = new ArrayList<>();
        for (UsbDevice device : devices.values()) {
            if (UsbPort.isAccessory(device) && UsbPort.physicalPort(device).equals(bus)
                    && !seenUsb.contains(device.getDeviceName())) matches.add(device);
        }
        if (matches.size() == 1 && !devices.containsKey(original)) {
            requestUsb(matches.get(0), token);
        } else if (android.os.SystemClock.elapsedRealtime() < deadline) {
            main.postDelayed(() -> findAccessory(token, bus, original, deadline), 250);
        } else {
            finishSession(token, getString(R.string.usb_timeout));
        }
    }

    private void beginWifi(String host) {
        int token = begin("Wi-Fi", "carlife");
        if (token < 0) return;
        Launch settings = launchSettings();
        sessions.execute(() -> {
            try {
                runReceiver(token, settings, "run_wifi", host);
            } catch (RuntimeException error) {
                main.post(() -> finishSession(token, errorText(error)));
            }
        });
    }

    /** As a car does it: a Wi-Fi network of its own, told over Bluetooth to the phone that knows the PIN. */
    private void beginCarLinkWifi() {
        String[] missing = CarLinkRadio.missing(this);
        if (missing.length > 0) {
            requestPermissions(missing, REQUEST_NEARBY);
            return;
        }
        int token = begin("Wi-Fi", "iccoa");
        if (token < 0) return;
        Launch settings = launchSettings();
        sessions.execute(() -> {
            try {
                Pairing car = carLinkPairing();
                main.post(() -> { if (active(token)) announceCarLink(token, settings, car); });
            } catch (IOException error) {
                main.post(() -> finishSession(token, errorText(error)));
            }
        });
    }

    private void announceCarLink(int token, Launch settings, Pairing car) {
        carLinkRadio = new CarLinkRadio(this, car, new CarLinkRadio.Listener() {
            @Override public void announced() {
                sessions.execute(() -> runCarLinkWifi(token, settings));
            }

            @Override public void log(String message) {
                if (!active(token)) return;
                addHistory(message);
                detail.setText(message);
            }

            @Override public void failed(String message) {
                finishSession(token, message);
            }
        });
        carLinkRadio.start();
    }

    /** One phone after the other, until the person ends it. */
    private void runCarLinkWifi(int token, Launch settings) {
        while (active(token)) {
            SessionSink sink = activeSink;
            if (sink == null || sink.token != token) return;
            CarLinkScreen screen = new CarLinkScreen(sink);
            HeadUnit unit = null;
            String reason;
            try {
                unit = new HeadUnit(carLinkPairing(), display(settings), screen);
                carLink = unit;
                reason = active(token) ? unit.run() : "";
            } catch (IOException | RuntimeException error) {
                if (!screen.waited) {
                    main.post(() -> finishSession(token, errorText(error)));
                    return;
                }
                reason = errorText(error);
            } finally {
                if (carLink == unit) carLink = null;
            }
            if (!reason.isEmpty()) screen.log(reason);
        }
    }

    private HeadUnit.Display display(Launch settings) {
        return new HeadUnit.Display(settings.width(), settings.height(), getResources().getDisplayMetrics().densityDpi, settings.fps(),
                preferences.getInt("carlink_audio", 0) == 1);
    }

    private record Launch(int width, int height, int fps, boolean honda, String touch, String protocol,
                          String version, String channel, String cuid, String registration, boolean encrypt) {}

    private Launch launchSettings() {
        ScreenProfile.Size size = ScreenProfile.select(preferences.getInt("screen_profile", 0),
                preferences.getInt("custom_width", 1280), preferences.getInt("custom_height", 720),
                screen.getWidth(), screen.getHeight(), preferences.getInt("rotation", 0) * 90);
        int profile = preferences.getInt("profile", 0);
        File registration = registrationFile();
        return new Launch(size.width(), size.height(), RATES[preferences.getInt("fps", 0)],
                profile == 0, TOUCH_PROFILES[touchMode], liveProtocol, AUTH_VERSIONS[profile],
                preferences.getString("auth_channel", ""), carlifeIdentity(),
                registration.isFile() ? registration.getAbsolutePath() : "", preferences.getBoolean("encrypt", false));
    }

    private String carlifeIdentity() {
        String issued = preferences.getString("auth_cuid", "");
        return issued.isEmpty() ? preferences.getString("local_cuid", "") : issued;
    }

    private int begin(String transport, String protocol) {
        if (!alive) return -1;
        if (surface == null || !surface.isValid()) {
            setStatus(getString(R.string.display_not_ready));
            return -1;
        }
        disconnect(false);
        int token = generation;
        busy = true;
        liveProtocol = protocol;
        touchMode = preferences.getInt("touch", 0);
        if (protocol.equals("iccoa")) touchMode = 2;
        disconnect.setEnabled(true);
        detail.setText("");
        Playback playback = new Playback(surface);
        playback.setMuted(preferences.getBoolean("muted", false));
        activeSink = new SessionSink(token, playback);
        history.clear();
        addHistory(protocolName(protocol) + " · " + transport);
        setStatus(getString(R.string.connecting));
        return token;
    }

    private void runReceiver(int token, Launch settings, String method, Object argument) {
        if (!active(token)) return;
        SessionSink sink = activeSink;
        if (sink == null || sink.token != token) return;
        PyObject engine = python("android_receiver").callAttr("Receiver", sink, settings.width(), settings.height(),
                settings.fps(), settings.honda(), settings.touch(), settings.version(), settings.channel(),
                settings.cuid(), settings.registration(), settings.encrypt());
        if (!active(token)) return;
        receiver = engine;
        try {
            if (active(token)) engine.callAttr(method, argument);
        } finally {
            if (receiver == engine) receiver = null;
            sink.mic.close();
        }
    }

    private void runCarLink(int token, Launch settings, UsbPort port) throws IOException {
        SessionSink sink = activeSink;
        if (sink == null || sink.token != token) return;
        HeadUnit unit = new HeadUnit(new HeadUnit.Transport() {
            @Override public byte[] read(int timeoutMs) {
                return port.read(16384, timeoutMs);
            }

            @Override public void write(byte[] header, byte[] body) throws IOException {
                port.writeRecord(header, body, 2000);
            }
        }, carLinkPairing(), display(settings), new CarLinkScreen(sink));
        carLink = unit;
        try {
            if (!active(token)) return;
            String reason = unit.run();
            main.post(() -> finishSession(token, reason));
        } finally {
            if (carLink == unit) carLink = null;
        }
    }

    /** Only the session thread uses it. */
    private Pairing carLinkPairing() throws IOException {
        if (carLinkPairing == null) carLinkPairing = new Pairing(new File(getNoBackupFilesDir(), "carlink-pairing"));
        return carLinkPairing;
    }

    private void forgetCarLinkPhones() {
        if (busy && liveProtocol.equals("iccoa")) disconnect(true);
        sessions.execute(() -> {
            String result;
            try {
                carLinkPairing().reset();
                result = getString(R.string.iccoa_forgotten);
                // The phone on the cable still has the old PIN and car ID.
                main.post(() -> {
                    if ("iccoa".equals(accessoryProtocol)) accessoryProtocol = "";
                });
            } catch (IOException error) {
                result = errorText(error);
            }
            String message = result;
            main.post(() -> {
                if (alive) Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            });
        });
    }

    private PyObject python(String module) {
        synchronized (Python.class) {
            if (!Python.isStarted()) Python.start(new AndroidPlatform(getApplicationContext()));
        }
        return Python.getInstance().getModule(module);
    }

    private boolean active(int token) {
        return alive && token == generation;
    }

    private void control(String method, Object... args) {
        PyObject engine = receiver;
        if (engine == null || (!connected && !("reset".equals(method) && negotiated))) return;
        try {
            engine.callAttr(method, args);
        } catch (RuntimeException error) {
            addHistory(errorText(error));
        }
    }

    private void key(int carLifeKey, int androidKey) {
        HeadUnit unit = carLink;
        if (unit != null) unit.key(androidKey);
        else control("key", carLifeKey);
    }

    private void refreshVideo() {
        HeadUnit unit = carLink;
        if (unit != null) unit.requestKeyFrame();
        else control("reset");
    }

    private boolean touch(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            acceptedGesture = connected;
            legacyContact[0] = event.getPointerId(0);
            legacyContact[1] = -1;
        }
        if (!connected || !acceptedGesture) return false;
        HeadUnit unit = carLink;
        int profile = touchMode;
        int action = event.getActionMasked();
        int maximum = profile == 1 ? 1 : profile == 2 ? 4 : 2;
        int count = event.getPointerCount();
        if (count > maximum) {
            // Finish the old gesture before accepting a different contact count.
            if (unit != null) unit.touch(MotionEvent.ACTION_CANCEL,
                    new int[]{event.getPointerId(0)}, new int[]{0}, new int[]{0});
            else control("cancel_touch");
            acceptedGesture = false;
            return true;
        }
        int index = action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP
                ? event.getActionIndex() : 0;
        if (profile == 0 && action == MotionEvent.ACTION_POINTER_DOWN) {
            legacyContact[legacyContact[0] == -1 ? 0 : 1] = event.getPointerId(index);
        }
        int[] ids = new int[count];
        int[] xs = new int[count];
        int[] ys = new int[count];
        for (int i = 0; i < count; i++) {
            int rawId = event.getPointerId(i);
            ids[i] = profile == 0 ? (rawId == legacyContact[0] ? 0 : 1) : rawId;
            xs[i] = ScreenProfile.coordinate(event.getX(i), projection.getWidth(), width);
            ys[i] = ScreenProfile.coordinate(event.getY(i), projection.getHeight(), height);
        }
        if (unit != null) unit.touch(event.getAction(), ids, xs, ys);
        else control("touch", action, index, ids, xs, ys);
        if (profile == 0 && action == MotionEvent.ACTION_POINTER_UP) legacyContact[ids[index]] = -1;
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) acceptedGesture = false;
        return true;
    }

    private void settings() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout options = column();
        options.setPadding(dp(22), 0, dp(22), dp(10));
        scroll.addView(options);
        String[] resolutions = new String[ScreenProfile.PRESETS.length + 1];
        resolutions[0] = getString(R.string.auto_display);
        for (int i = 1; i < ScreenProfile.PRESETS.length; i++) {
            int[] size = ScreenProfile.PRESETS[i];
            resolutions[i] = getString(R.string.resolution_value, size[0], size[1]);
        }
        resolutions[ScreenProfile.CUSTOM] = getString(R.string.custom_display);
        Spinner resolution = select(options, R.string.format, resolutions, "screen_profile");
        LinearLayout dimensions = row();
        EditText customWidth = dimension(dimensions, R.string.custom_width, "custom_width", 1280);
        EditText customHeight = dimension(dimensions, R.string.custom_height, "custom_height", 720);
        options.addView(dimensions);
        dimensions.setVisibility(resolution.getSelectedItemPosition() == ScreenProfile.CUSTOM ? View.VISIBLE : View.GONE);
        resolution.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int i, long id) {
                dimensions.setVisibility(i == ScreenProfile.CUSTOM ? View.VISIBLE : View.GONE);
            }
        });
        Spinner rotation = select(options, R.string.rotation, new String[]{"0°", "90°", "180°", "270°"}, "rotation");
        Spinner scale = select(options, R.string.scaling,
                new String[]{getString(R.string.fit), getString(R.string.fill)}, "scale");
        Spinner fps = select(options, R.string.fps, new String[]{"30", "24", "25", "60"}, "fps");
        Spinner profile = select(options, R.string.profile,
                new String[]{"CarLife v2 · Honda", "CarLife v1", "CarLife 2.1", "CarLife 3.0", "CarLife 3.1",
                        "CarLife 4.0", "CarLife 4.1"}, "profile");
        EditText channel = credential(options, R.string.auth_channel, "auth_channel");
        EditText cuid = credential(options, R.string.auth_cuid, "auth_cuid");
        Switch encrypted = new Switch(this);
        encrypted.setText(R.string.require_encryption);
        encrypted.setChecked(preferences.getBoolean("encrypt", false));
        options.addView(encrypted);
        options.addView(button(R.string.import_registration, () -> {
            Intent select = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            select.setType("*/*");
            select.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(select, REQUEST_REGISTRATION);
        }));
        options.addView(button(R.string.clear_registration, () -> {
            new AtomicFile(registrationFile()).delete();
            Toast.makeText(this, R.string.registration_removed, Toast.LENGTH_SHORT).show();
        }));
        Spinner touch = select(options, R.string.touch_profile, new String[]{"Legacy dual", "Legacy single", "Action3"}, "touch");
        Spinner carLinkAudio = select(options, R.string.iccoa_audio, new String[]{"AAC", "PCM"}, "carlink_audio");
        options.addView(button(R.string.iccoa_forget, this::forgetCarLinkPhones));
        Switch muted = new Switch(this);
        muted.setText(R.string.mute);
        muted.setChecked(preferences.getBoolean("muted", false));
        options.addView(muted);
        options.addView(text(getString(R.string.mode_reconnect), 13, SECONDARY));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.settings).setView(scroll)
                .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.done, null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            int w = preferences.getInt("custom_width", 1280), h = preferences.getInt("custom_height", 720);
            if (resolution.getSelectedItemPosition() == ScreenProfile.CUSTOM) {
                try {
                    w = Integer.parseInt(customWidth.getText().toString());
                    h = Integer.parseInt(customHeight.getText().toString());
                    ScreenProfile.validate(w, h);
                } catch (IllegalArgumentException error) {
                    customWidth.setError(getString(R.string.invalid_resolution));
                    return;
                }
            }
            preferences.edit().putInt("screen_profile", resolution.getSelectedItemPosition())
                    .putInt("custom_width", w).putInt("custom_height", h)
                    .putInt("rotation", rotation.getSelectedItemPosition())
                    .putInt("scale", scale.getSelectedItemPosition()).putBoolean("fill", scale.getSelectedItemPosition() == 1)
                    .putInt("fps", fps.getSelectedItemPosition()).putInt("profile", profile.getSelectedItemPosition())
                    .putString("auth_channel", channel.getText().toString().trim())
                    .putString("auth_cuid", cuid.getText().toString().trim()).putBoolean("encrypt", encrypted.isChecked())
                    .putInt("touch", touch.getSelectedItemPosition())
                    .putInt("carlink_audio", carLinkAudio.getSelectedItemPosition()).putBoolean("muted", muted.isChecked()).apply();
            SessionSink sink = activeSink;
            boolean mute = muted.isChecked();
            if (sink != null) media.execute(() -> sink.player.setMuted(mute));
            fitProjection();
            dialog.dismiss();
        }));
        dialog.show();
    }

    private EditText dimension(LinearLayout parent, int label, String key, int fallback) {
        EditText input = new EditText(this);
        input.setHint(label);
        input.setContentDescription(getString(label));
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setSingleLine();
        input.setText(Integer.toString(preferences.getInt(key, fallback)));
        parent.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        return input;
    }

    private EditText credential(LinearLayout parent, int label, String key) {
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setHint(label);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(128)});
        input.setText(preferences.getString(key, ""));
        parent.addView(input);
        return input;
    }

    private File registrationFile() {
        return new File(getFilesDir(), "carlife-registration.json");
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REQUEST_REGISTRATION || result != RESULT_OK || data == null || data.getData() == null) return;
        try (var stream = getContentResolver().openInputStream(data.getData())) {
            if (stream == null) throw new IOException("Missing registration stream");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int n; (n = stream.read(buffer)) > 0;) {
                if (bytes.size() + n > 32768) throw new IOException("Registration file exceeds 32 KiB");
                bytes.write(buffer, 0, n);
            }
            org.json.JSONObject document = new org.json.JSONObject(bytes.toString("UTF-8"));
            if (!document.has("certificate") && !document.has("uuid")) throw new IOException("Missing registration fields");
            AtomicFile file = new AtomicFile(registrationFile());
            var output = file.startWrite();
            try {
                bytes.writeTo(output);
                file.finishWrite(output);
            } catch (IOException failed) {
                file.failWrite(output);
                throw failed;
            }
            Toast.makeText(this, R.string.registration_saved, Toast.LENGTH_SHORT).show();
        } catch (IOException | org.json.JSONException error) {
            Toast.makeText(this, R.string.registration_invalid, Toast.LENGTH_LONG).show();
        }
    }

    private void toggleVoice() {
        if (!connected) return;
        HeadUnit unit = carLink;
        if (unit != null) {
            unit.voice();
            return;
        }
        if (!liveProtocol.equals("carlife")) return;
        if (microphoneAllowed) {
            microphoneAllowed = false;
            SessionSink sink = activeSink;
            if (sink != null) sink.stopMicrophone();
            control("key", 0x22);
            voiceButton.setText(R.string.voice);
        } else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            enableVoice();
        } else {
            microphoneRequestGeneration = generation;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_MIC);
        }
    }

    private void enableVoice() {
        microphoneAllowed = true;
        voiceButton.setText(R.string.stop_voice);
        control("key", 0x21);
    }

    /** The phone opens and closes the microphone of its car. */
    private void listenForPhone(boolean on) {
        SessionSink sink = activeSink;
        HeadUnit unit = carLink;
        carLinkListens = on && unit != null && sink != null;
        if (!carLinkListens) {
            if (sink != null) sink.mic.stop();
            if (detail.getText().toString().equals(getString(R.string.phone_listens))) detail.setText("");
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            microphoneRequestGeneration = generation;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_MIC);
            return;
        }
        String said = getString(sink.mic.start(this, unit::microphone) ? R.string.phone_listens : R.string.no_microphone);
        addHistory(said);
        detail.setText(said);
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (request == REQUEST_NEARBY) {
            if (CarLinkRadio.missing(this).length == 0) beginCarLinkWifi();
            else Toast.makeText(this, R.string.radio_permission, Toast.LENGTH_LONG).show();
            return;
        }
        if (request == REQUEST_MIC && liveProtocol.equals("iccoa")) {
            if (microphoneRequestGeneration == generation && carLinkListens && grants.length > 0
                    && grants[0] == PackageManager.PERMISSION_GRANTED) listenForPhone(true);
            return;
        }
        if (request == REQUEST_MIC && microphoneRequestGeneration == generation &&
                connected && grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) enableVoice();
    }

    private void keyboard() {
        UsbPort port = activeUsb;
        if (!connected || port == null) return;
        int token = generation;
        LinearLayout form = column();
        form.setPadding(dp(22), 0, dp(22), dp(10));
        EditText input = new EditText(this);
        input.setHint(R.string.keyboard_hint);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4096)});
        form.addView(input);
        new AlertDialog.Builder(this).setTitle(R.string.usb_keyboard).setView(form)
                .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.send, (dialog, button) -> {
            String value = input.getText().toString();
            discovery.execute(() -> {
                try {
                    if (!active(token)) return;
                    PyObject codec = python("hu_lab.keyboard_reports");
                    byte[] reports = codec.callAttr("packed_reports", value, "us").toJava(byte[].class);
                    byte[] descriptor = codec.get("KEYBOARD_REPORT_DESCRIPTOR").toJava(byte[].class);
                    if (reports.length > 0) port.sendKeyboard(descriptor, reports, () -> active(token));
                } catch (IOException | RuntimeException failure) {
                    main.post(() -> {
                        if (active(token)) Toast.makeText(this, errorText(failure), Toast.LENGTH_LONG).show();
                    });
                }
            });
        }).show();
    }

    private Spinner select(LinearLayout parent, int title, String[] choices, String key) {
        TextView label = text(getString(title), 13, SECONDARY);
        label.setPadding(0, dp(8), 0, 0);
        parent.addView(label);
        Spinner spinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, choices);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(preferences.getInt(key, 0));
        parent.addView(spinner, new LinearLayout.LayoutParams(-1, dp(44)));
        return spinner;
    }

    private void startDemo() {
        int token = begin("Local H.264 demo", "carlife");
        if (token < 0) return;
        width = 640;
        height = 360;
        fitProjection();
        media.execute(() -> main.post(() -> {
            if (active(token)) playDemo(token);
        }));
    }

    private void playDemo(int token) {
        demo = new MediaPlayer();
        try (AssetFileDescriptor asset = getAssets().openFd("demo.mp4")) {
            demo.setDataSource(asset);
            demo.setSurface(surface);
            demo.setLooping(true);
            demo.setOnPreparedListener(player -> {
                if (!active(token)) return;
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                player.start();
            });
            demo.setOnInfoListener((player, what, extra) -> {
                if (active(token) && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    setStatus(getString(R.string.demo_running));
                    detail.setText(R.string.demo_playing);
                }
                return false;
            });
            demo.setOnErrorListener((player, what, extra) -> {
                finishSession(token, "H.264 demo: " + what + " / " + extra);
                return true;
            });
            demo.prepareAsync();
        } catch (IOException | RuntimeException error) {
            finishSession(token, errorText(error));
        }
    }

    private void disconnect(boolean report) {
        generation++;
        permissionPending = false;
        permissionDevice = null;
        HeadUnit unit = carLink;
        if (unit != null) unit.close();
        if (carLinkRadio != null) carLinkRadio.close();
        carLinkRadio = null;
        carLinkListens = false;
        if (pairing != null) pairing.setText("");
        connected = false;
        negotiated = false;
        microphoneAllowed = false;
        activeUsb = null;
        SessionSink oldSink = activeSink;
        activeSink = null;
        if (oldSink != null) {
            oldSink.video.close();
            stopping.execute(oldSink.mic::close);
        }
        if (voiceButton != null) voiceButton.setText(R.string.voice);
        if (resetButton != null) refreshControls();
        acceptedGesture = false;
        busy = false;
        if (disconnect != null) disconnect.setEnabled(false);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (demo != null) {
            demo.release();
            demo = null;
        }
        PyObject oldReceiver = receiver;
        receiver = null;
        if (oldReceiver != null) stopping.execute(() -> oldReceiver.callAttr("stop"));
        if (route != null) showCluster("", 0, "", "", null, null);
        if (report) {
            setStatus(getString(R.string.disconnected));
            detail.setText("");
        }
    }

    private void finishSession(int token, String message) {
        if (!active(token)) return;
        disconnect(true);
        if (!message.isEmpty()) {
            detail.setText(message);
            addHistory(message);
        }
    }

    private void refreshControls() {
        homeButton.setEnabled(connected);
        backButton.setEnabled(homeButton.isEnabled());
        resetButton.setEnabled(connected || negotiated);
        voiceButton.setEnabled(connected);
        keyboardButton.setEnabled(connected && liveProtocol.equals("carlife") && activeUsb != null);
    }

    private void setStatus(String value) {
        status.setText(value);
        addHistory(value);
    }

    private void addHistory(String entry) {
        if (history.size() >= 40) history.remove(0);
        history.add(entry);
    }

    private String appVersion() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException missing) {
            return "";
        }
    }

    private void showDiagnostics() {
        String report = getString(R.string.app_name) + " " + appVersion() + "\n" + String.join("\n", history)
                + (detail.length() == 0 ? "" : "\n" + detail.getText());
        ScrollView scroll = new ScrollView(this);
        TextView reportText = text(report, 14, Color.WHITE);
        reportText.setTextIsSelectable(true);
        reportText.setPadding(dp(18), dp(8), dp(18), dp(8));
        scroll.addView(reportText);
        new AlertDialog.Builder(this).setTitle(R.string.diagnostics).setView(scroll)
                .setNegativeButton(R.string.done, null).setPositiveButton(R.string.copy, (dialog, button) -> {
                    getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("NewEra Emulator", report));
                    Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show();
                }).show();
    }

    private void showCluster(String road, int distance, String title, String artist, Bitmap icon, Bitmap artwork) {
        route.setText(road + (distance > 0 ? (road.isEmpty() ? "" : " · ") + getString(R.string.distance, distance) : ""));
        track.setText(title + (artist.isEmpty() ? "" : " · " + artist));
        routeIcon.setImageBitmap(icon);
        routeIcon.setVisibility(icon == null ? View.GONE : View.VISIBLE);
        cover.setImageBitmap(artwork);
        cover.setVisibility(artwork == null ? View.GONE : View.VISIBLE);
    }

    static Bitmap preview(byte[] data) {
        if (data.length == 0) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        int max = Math.max(options.outWidth, options.outHeight);
        if (max <= 0 || max > 8192) return null;
        options.inSampleSize = 1;
        while (max / options.inSampleSize > 160) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        return BitmapFactory.decodeByteArray(data, 0, data.length, options);
    }

    private static String errorText(Throwable error) {
        String message = error.getMessage();
        return message == null || message.isEmpty() ? error.getClass().getSimpleName() : message;
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
        surface = new Surface(texture);
    }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {}
    @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {}

    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
        disconnect(busy);
        Surface retired = surface;
        surface = null;
        media.execute(() -> {
            if (retired != null) retired.release();
            texture.release();
        });
        return false;
    }

    @Override protected void onStop() {
        super.onStop();
        if (busy && !permissionPending) disconnect(true);
    }

    @Override protected void onDestroy() {
        disconnect(false);
        alive = false;
        projection.setSurfaceTextureListener(null);
        Surface retired = surface;
        surface = null;
        if (retired != null) media.execute(retired::release);
        media.shutdown();
        sessions.shutdown();
        discovery.shutdown();
        stopping.shutdown();
        unregisterReceiver(usbPermission);
        super.onDestroy();
    }

    /** Shows what a CarLink phone sends. All calls come from the session thread. */
    private final class CarLinkScreen implements HeadUnit.Listener {
        private static final int MEDIA_LANE = 3;
        private final SessionSink sink;
        private long packets, bytes, sounds, reported;
        private boolean pcm;
        volatile boolean waited;

        CarLinkScreen(SessionSink sink) {
            this.sink = sink;
        }

        @Override public void waiting(String pin) {
            waited = true;
            sink.post(() -> {
                connected = false;
                negotiated = false;
                refreshControls();
                pairing.setText(getString(R.string.iccoa_pin, pin));
                setStatus(getString(R.string.iccoa_waiting));
            });
        }

        @Override public void paired(String phone) {
            sink.post(() -> {
                pairing.setText("");
                addHistory(phone);
                setStatus(getString(R.string.negotiating));
            });
        }

        @Override public void playing() {
            sink.stage("streaming");
        }

        @Override public void picture(int width, int height, int fps) {
            sink.videoMode(width, height, fps);
        }

        @Override public void video(byte[] accessUnit, long milliseconds) {
            packets++;
            bytes += accessUnit.length;
            sink.video(accessUnit, milliseconds);
            long now = android.os.SystemClock.elapsedRealtime();
            if (now - reported >= 1000) {
                reported = now;
                sink.stats(packets, bytes, sounds);
            }
        }

        @Override public void aac(byte[] frame, int rate, int channels) {
            sounds++;
            try {
                sink.aac(frame, rate, channels);
            } catch (IOException | RuntimeException error) {
                log(errorText(error));
            }
        }

        @Override public void pcm(byte[] samples) {
            sounds++;
            if (!pcm) sink.audioMode(MEDIA_LANE, 48000, 2, 16);
            pcm = true;
            sink.audio(MEDIA_LANE, samples);
        }

        @Override public void microphone(boolean on) {
            sink.post(() -> listenForPhone(on));
        }

        @Override public void log(String message) {
            sink.post(() -> {
                addHistory(message);
                detail.setText(message);
            });
        }
    }

    public final class SessionSink {
        private final int token;
        private final Playback player;
        private final MicCapture mic = new MicCapture();
        private final VideoPipeline video;
        private long waitForPictureUntil;
        private long nextRecovery;

        SessionSink(int token, Playback player) {
            this.token = token;
            this.player = player;
            video = new VideoPipeline(media, player, new VideoPipeline.Listener() {
                @Override public void firstFrame() {
                    post(() -> {
                        connected = true;
                        refreshControls();
                        setStatus(getString(R.string.streaming, protocolName(liveProtocol), width, height, frameRate));
                    });
                }

                @Override public void recovery() {
                    post(() -> {
                        long now = android.os.SystemClock.elapsedRealtime();
                        if (now < nextRecovery) return;
                        nextRecovery = now + 2000;
                        refreshVideo();
                    });
                }

                @Override public void failed(Exception error) {
                    post(() -> finishSession(token, getString(R.string.video_failure, errorText(error))));
                }
            });
        }

        private void post(Runnable ui) {
            main.post(() -> { if (active(token)) ui.run(); });
        }

        public void stage(String stage) {
            post(() -> {
                if (stage.equals("streaming")) {
                    if (!negotiated) {
                        negotiated = true;
                        connected |= video.stats().decoded() > 0;
                        waitForPictureUntil = android.os.SystemClock.elapsedRealtime() + 12000;
                        refreshControls();
                        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        if (connected) {
                            setStatus(getString(R.string.streaming, protocolName(liveProtocol), width, height, frameRate));
                        } else {
                            setStatus(getString(R.string.wait_video));
                            pollFirstPicture();
                        }
                    }
                } else {
                    setStatus(getString(R.string.negotiating));
                }
            });
        }

        private void pollFirstPicture() {
            if (!active(token) || connected || !negotiated) return;
            if (android.os.SystemClock.elapsedRealtime() >= waitForPictureUntil) {
                setStatus(getString(R.string.no_video_yet));
                return;
            }
            video.drain();
            main.postDelayed(this::pollFirstPicture, 120);
        }

        public void videoMode(int w, int h, int fps) {
            if (!active(token)) return;
            post(() -> {
                width = w;
                height = h;
                frameRate = fps;
                fitProjection();
                if (connected) setStatus(getString(R.string.streaming, protocolName(liveProtocol), width, height, frameRate));
            });
            video.mode(w, h);
        }

        public void video(byte[] payload, long timestamp) {
            if (active(token)) video.offer(payload, timestamp);
        }

        public void stats(long videoPackets, long bytes, long audio) {
            if (!active(token)) return;
            VideoPipeline.Stats counters = video.stats();
            post(() -> detail.setText(getString(R.string.stream_counters, videoPackets, counters.decoded(),
                    counters.dropped(), audio)));
        }

        public void audioMode(int channel, int rate, int channels, int bits) {
            if (active(token)) player.audioMode(channel, rate, channels, bits);
        }

        public void audio(int channel, byte[] payload) {
            if (active(token)) player.audio(channel, payload);
        }

        public void aac(byte[] payload, int rate, int channels) throws IOException {
            if (active(token)) player.aac(payload, rate, channels);
        }

        public void audioControl(int channel, String action) {
            if (active(token)) player.audioControl(channel, action);
        }

        public void cluster(String road, int distance, String title, String artist, byte[] arrow, byte[] art) {
            if (!active(token)) return;
            Bitmap icon = preview(arrow), artwork = preview(art);
            post(() -> showCluster(road, distance, title, artist, icon, artwork));
        }

        public boolean startMicrophone() {
            return active(token) && microphoneAllowed && mic.start(MainActivity.this);
        }

        public byte[] microphonePacket() {
            return active(token) && microphoneAllowed ? mic.packet() : null;
        }

        public void stopMicrophone() {
            mic.stop();
        }

        public void finished(String message) {
            post(() -> finishSession(token, message));
        }
    }
}
