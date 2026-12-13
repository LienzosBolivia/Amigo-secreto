package bo.lienzos.amigosecreto;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.telephony.SmsMessage;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import bo.lienzos.amigosecreto.core.PhoneNormalizer;
import bo.lienzos.amigosecreto.core.SecretSantaDraw;
import bo.lienzos.amigosecreto.core.SecretSantaDraw.Assignment;
import bo.lienzos.amigosecreto.core.SecretSantaDraw.Exclusion;
import bo.lienzos.amigosecreto.core.SecretSantaDraw.Participant;

public class MainActivity extends Activity implements SmsStatusBus.Listener {

    private static final int REQ_ROLE_SMS = 1001;
    private static final int REQ_RESTORE_SMS = 1002;
    private static final int REQ_PERMISSIONS = 1003;
    private static final long DRAW_SEND_INTERVAL_MS = 1500L;
    private static final long CLEANUP_DELAY_MS = 2500L;
    private static final long SMS_SEND_TIMEOUT_MS = 60000L;

    private static final int ROW_PENDING = 0;
    private static final int ROW_SENDING = 1;
    private static final int ROW_CONFIRMED = 2;
    private static final int ROW_UNCONFIRMED = 3;
    private static final int ROW_FAILED = 4;

    private static final class DrawRowState {
        final Participant giver;
        String sendId;
        String preparedMessage;
        String statusText;
        int state;
        TextView statusView;
        Button retryButton;
        Runnable timeoutRunnable;

        DrawRowState(Participant giver, String sendId, String preparedMessage) {
            this.giver = giver;
            this.sendId = sendId;
            this.preparedMessage = preparedMessage;
            this.statusText = "Pendiente";
            this.state = ROW_PENDING;
        }
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SecureRandom secureRandom = new SecureRandom();

    private final List<Participant> participants = new ArrayList<Participant>();
    private final List<Exclusion> exclusions = new ArrayList<Exclusion>();
    private final List<DrawRowState> drawRows = new ArrayList<DrawRowState>();
    private final List<SmsSender.SimOption> simOptions = new ArrayList<SmsSender.SimOption>();

    private int selectedSimId = -1;
    private boolean testSending = false;
    private int testState = ROW_PENDING;
    private String activeTestSendId = null;
    private String lastTestPhone = null;

    private boolean drawRunning = false;
    private int drawActiveIndex = -1;

    // Role UI
    private LinearLayout cardRoleInactive;
    private LinearLayout cardRoleActive;
    private TextView txtRoleActiveDesc;
    private Button btnRestoreRoleTop;
    private Button btnRestoreRoleDraw;

    // SIM & Tabs
    private Spinner spinnerSim;
    private Button tabTest;
    private Button tabDraw;
    private LinearLayout panelTest;
    private LinearLayout panelDraw;

    // Tab 1: Test SMS
    private EditText inputTestPhone;
    private EditText inputTestMessage;
    private TextView txtTestCounter;
    private Button btnSendTest;
    private TextView txtTestStatus;
    private Button btnSweepHistory;
    private Button btnClearTest;

    // Tab 2: Draw
    private TextView txtParticipantsHeader;
    private EditText inputPartName;
    private EditText inputPartPhone;
    private Button btnAddParticipant;
    private Button btnToggleBulk;
    private LinearLayout bulkPanel;
    private EditText inputBulkList;
    private Button btnImportBulk;
    private LinearLayout participantsContainer;

    private Spinner spinnerExclGiver;
    private Spinner spinnerExclReceiver;
    private CheckBox chkExclBoth;
    private Button btnAddExclusion;
    private LinearLayout exclusionsContainer;

    private EditText inputDrawTemplate;
    private TextView txtDrawTemplateCounter;
    private Button btnStartDraw;
    private TextView txtDrawStatus;
    private LinearLayout drawResultsContainer;
    private Button btnClearDraw;

    private final Runnable cleanupSweepRunnable = new Runnable() {
        @Override
        public void run() {
            int removed = SmsHistoryCleaner.getInstance().sweep(MainActivity.this);
            if (testState == ROW_CONFIRMED && lastTestPhone != null) {
                String current = txtTestStatus.getText().toString();
                if (current.contains("Verificando que no quede")) {
                    txtTestStatus.setText(
                            "✓ Confirmado por la red: el SMS salió correctamente (" + lastTestPhone + ").\n"
                                    + "Historial local verificado: no se conservó copia (limpieza adicional: " + removed + ").\n"
                                    + "Ya puedes despreocuparte: tu línea confirmó el envío.");
                }
            }
            if (!drawRunning && !drawRows.isEmpty()) {
                updateDrawSummaryStatus(removed);
            }
        }
    };

    private final Runnable testTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (testState != ROW_SENDING || activeTestSendId == null) {
                return;
            }
            testSending = false;
            testState = ROW_UNCONFIRMED;
            updateKeepScreenOn();
            refreshRoleState();
            txtTestStatus.setTextColor(getColor(R.color.notice_text));
            txtTestStatus.setText(
                    "⏳ El teléfono entregó el SMS a la red (" + lastTestPhone + "), pero la operadora aún no confirmó tras 60 s.\n"
                            + "Es posible que ya se haya enviado: verifica con el destinatario antes de enviar otro para evitar doble cobro.\n"
                            + "Si llega la confirmación de la red, este estado se actualizará solo a ✓ Confirmado.");
        }
    };

    private final Runnable drawDispatchRunnable = new Runnable() {
        @Override
        public void run() {
            dispatchCurrentDrawSms();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SmsStatusBus.getInstance().ensureRegistered(this);
        SmsStatusBus.getInstance().setListener(this);
        setContentView(R.layout.activity_main);
        applySystemBarInsets();
        bindViews();
        wireEvents();
        refreshSimOptions();
        refreshParticipantsUi();
        refreshRoleState();
        updateTestCounter();
        updateDrawTemplateCounter();
    }

    @Override
    protected void onResume() {
        super.onResume();
        SmsStatusBus.getInstance().ensureRegistered(this);
        SmsStatusBus.getInstance().setListener(this);
        refreshRoleState();
        refreshSimOptions();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        SmsStatusBus.getInstance().setListener(null);
        SmsStatusBus.getInstance().clear();
        SmsHistoryCleaner.getInstance().clearSession();
        wipeDrawMessagesFromMemory();
        super.onDestroy();
    }

    private boolean hasAnySendingDrawRow() {
        for (int i = 0; i < drawRows.size(); i++) {
            if (drawRows.get(i).state == ROW_SENDING) {
                return true;
            }
        }
        return false;
    }

    private void updateKeepScreenOn() {
        if (testSending || drawRunning || hasAnySendingDrawRow()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_ROLE_SMS || requestCode == REQ_RESTORE_SMS) {
            refreshRoleState();
            if (requestCode == REQ_ROLE_SMS && SmsRoleHelper.isDefaultSmsApp(this)) {
                requestOptionalPermissionsIfNeeded();
            }
            refreshSimOptions();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS) {
            refreshSimOptions();
        }
    }

    private void applySystemBarInsets() {
        final ScrollView scroll = (ScrollView) findViewById(R.id.root_scroll);
        final LinearLayout container = (LinearLayout) findViewById(R.id.root_container);
        final int baseLeft = container.getPaddingLeft();
        final int baseTop = container.getPaddingTop();
        final int baseRight = container.getPaddingRight();
        final int baseBottom = container.getPaddingBottom();

        scroll.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int left = 0;
                int top = 0;
                int right = 0;
                int bottom = 0;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Insets sys = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                    left = sys.left;
                    top = sys.top;
                    right = sys.right;
                    bottom = sys.bottom;
                } else {
                    left = insets.getSystemWindowInsetLeft();
                    top = insets.getSystemWindowInsetTop();
                    right = insets.getSystemWindowInsetRight();
                    bottom = insets.getSystemWindowInsetBottom();
                }
                container.setPadding(
                        baseLeft + left,
                        baseTop + top,
                        baseRight + right,
                        baseBottom + bottom);
                return insets;
            }
        });
    }

    private void bindViews() {
        cardRoleInactive = (LinearLayout) findViewById(R.id.card_role_inactive);
        cardRoleActive = (LinearLayout) findViewById(R.id.card_role_active);
        txtRoleActiveDesc = (TextView) findViewById(R.id.txt_role_active_desc);
        btnRestoreRoleTop = (Button) findViewById(R.id.btn_restore_role_top);
        btnRestoreRoleDraw = (Button) findViewById(R.id.btn_restore_role_draw);

        spinnerSim = (Spinner) findViewById(R.id.spinner_sim);
        tabTest = (Button) findViewById(R.id.tab_test);
        tabDraw = (Button) findViewById(R.id.tab_draw);
        panelTest = (LinearLayout) findViewById(R.id.panel_test);
        panelDraw = (LinearLayout) findViewById(R.id.panel_draw);

        inputTestPhone = (EditText) findViewById(R.id.input_test_phone);
        inputTestMessage = (EditText) findViewById(R.id.input_test_message);
        txtTestCounter = (TextView) findViewById(R.id.txt_test_counter);
        btnSendTest = (Button) findViewById(R.id.btn_send_test);
        txtTestStatus = (TextView) findViewById(R.id.txt_test_status);
        btnSweepHistory = (Button) findViewById(R.id.btn_sweep_history);
        btnClearTest = (Button) findViewById(R.id.btn_clear_test);

        txtParticipantsHeader = (TextView) findViewById(R.id.txt_participants_header);
        inputPartName = (EditText) findViewById(R.id.input_part_name);
        inputPartPhone = (EditText) findViewById(R.id.input_part_phone);
        btnAddParticipant = (Button) findViewById(R.id.btn_add_participant);
        btnToggleBulk = (Button) findViewById(R.id.btn_toggle_bulk);
        bulkPanel = (LinearLayout) findViewById(R.id.bulk_panel);
        inputBulkList = (EditText) findViewById(R.id.input_bulk_list);
        btnImportBulk = (Button) findViewById(R.id.btn_import_bulk);
        participantsContainer = (LinearLayout) findViewById(R.id.participants_container);

        spinnerExclGiver = (Spinner) findViewById(R.id.spinner_excl_giver);
        spinnerExclReceiver = (Spinner) findViewById(R.id.spinner_excl_receiver);
        chkExclBoth = (CheckBox) findViewById(R.id.chk_excl_both);
        btnAddExclusion = (Button) findViewById(R.id.btn_add_exclusion);
        exclusionsContainer = (LinearLayout) findViewById(R.id.exclusions_container);

        inputDrawTemplate = (EditText) findViewById(R.id.input_draw_template);
        txtDrawTemplateCounter = (TextView) findViewById(R.id.txt_draw_template_counter);
        btnStartDraw = (Button) findViewById(R.id.btn_start_draw);
        txtDrawStatus = (TextView) findViewById(R.id.txt_draw_status);
        drawResultsContainer = (LinearLayout) findViewById(R.id.draw_results_container);
        btnClearDraw = (Button) findViewById(R.id.btn_clear_draw);
    }

    private void wireEvents() {
        findViewById(R.id.btn_activate_role).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestSmsRole();
            }
        });

        findViewById(R.id.btn_restricted_settings).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showRestrictedSettingsGuide();
            }
        });

        View.OnClickListener restoreListener = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                restoreDefaultSmsApp();
            }
        };
        btnRestoreRoleTop.setOnClickListener(restoreListener);
        btnRestoreRoleDraw.setOnClickListener(restoreListener);

        tabTest.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectTab(true);
            }
        });
        tabDraw.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectTab(false);
            }
        });

        spinnerSim.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < simOptions.size()) {
                    selectedSimId = simOptions.get(position).getSubscriptionId();
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                selectedSimId = -1;
            }
        });

        inputTestMessage.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                updateTestCounter();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        inputDrawTemplate.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                updateDrawTemplateCounter();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        btnSendTest.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendSingleTestSms();
            }
        });

        btnSweepHistory.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sweepHistoryNow();
            }
        });

        btnClearTest.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearTestFields();
            }
        });

        btnAddParticipant.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                addSingleParticipant();
            }
        });

        btnToggleBulk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean visible = bulkPanel.getVisibility() == View.VISIBLE;
                bulkPanel.setVisibility(visible ? View.GONE : View.VISIBLE);
            }
        });

        btnImportBulk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                importBulkParticipants();
            }
        });

        btnAddExclusion.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                addSelectedExclusion();
            }
        });

        btnStartDraw.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                promptAndStartDraw();
            }
        });

        btnClearDraw.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearDrawWithConfirmIfActive();
            }
        });
    }

    private void selectTab(boolean showTest) {
        panelTest.setVisibility(showTest ? View.VISIBLE : View.GONE);
        panelDraw.setVisibility(showTest ? View.GONE : View.VISIBLE);

        tabTest.setBackgroundResource(showTest ? R.drawable.bg_tab_active : R.drawable.bg_tab_inactive);
        tabTest.setTextColor(getColor(showTest ? android.R.color.white : R.color.btn_secondary_text));

        tabDraw.setBackgroundResource(showTest ? R.drawable.bg_tab_inactive : R.drawable.bg_tab_active);
        tabDraw.setTextColor(getColor(showTest ? R.color.btn_secondary_text : android.R.color.white));
    }

    private void refreshRoleState() {
        boolean isDefault = SmsRoleHelper.isDefaultSmsApp(this);
        cardRoleInactive.setVisibility(isDefault ? View.GONE : View.VISIBLE);
        cardRoleActive.setVisibility(isDefault ? View.VISIBLE : View.GONE);
        btnRestoreRoleDraw.setVisibility(isDefault ? View.VISIBLE : View.GONE);

        String prevLabel = SmsRoleHelper.getPreviousSmsAppLabel(this);
        if (prevLabel != null && !prevLabel.isEmpty()) {
            String restoreText = "Restaurar " + prevLabel;
            btnRestoreRoleTop.setText(restoreText);
            btnRestoreRoleDraw.setText(restoreText);
            txtRoleActiveDesc.setText(
                    "Al terminar tus envíos, vuelve a seleccionar " + prevLabel + " como tu app de SMS habitual.");
        } else {
            btnRestoreRoleTop.setText(R.string.btn_restore_role);
            btnRestoreRoleDraw.setText(R.string.btn_restore_role);
            txtRoleActiveDesc.setText(R.string.role_active_desc);
        }

        btnSendTest.setEnabled(isDefault && !testSending);
        btnSweepHistory.setEnabled(isDefault && !testSending);
        updateDrawControlsEnabled(isDefault);
    }

    private void requestOptionalPermissionsIfNeeded() {
        List<String> needed = new ArrayList<String>();
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.READ_PHONE_STATE);
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!needed.isEmpty()) {
            requestPermissions(needed.toArray(new String[needed.size()]), REQ_PERMISSIONS);
        }
    }

    private void requestSmsRole() {
        try {
            Intent intent = SmsRoleHelper.createRequestDefaultSmsIntent(this);
            startActivityForResult(intent, REQ_ROLE_SMS);
        } catch (Exception e) {
            txtTestStatus.setText("No se pudo abrir el selector del rol SMS. Revisa las aplicaciones predeterminadas en Ajustes.");
        }
    }

    private void showRestrictedSettingsGuide() {
        new AlertDialog.Builder(this)
                .setTitle("Configuración restringida (Android 13–16)")
                .setMessage(
                        "Si Android bloquea o deshabilita el rol o permiso SMS para este APK:\n\n"
                                + "1. Toca \"Abrir info de la app\" abajo.\n"
                                + "2. Toca el menú de 3 puntos (⋮) arriba a la derecha.\n"
                                + "3. Selecciona \"Permitir configuración restringida\" y confirma con tu huella o PIN.\n"
                                + "4. Vuelve aquí y toca \"Activar rol SMS temporal\".")
                .setPositiveButton("Abrir info de la app", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        try {
                            startActivity(SmsRoleHelper.createAppDetailsIntent(MainActivity.this));
                        } catch (Exception ignored) {
                        }
                    }
                })
                .setNegativeButton("Cerrar", null)
                .show();
    }

    private void restoreDefaultSmsApp() {
        SmsHistoryCleaner.getInstance().sweep(this);
        try {
            Intent intent = SmsRoleHelper.createRestoreDefaultSmsIntent(this);
            startActivityForResult(intent, REQ_RESTORE_SMS);
        } catch (Exception e) {
            new AlertDialog.Builder(this)
                    .setTitle("Restaurar app de SMS")
                    .setMessage("Abre Ajustes → Aplicaciones → Aplicaciones predeterminadas → App de SMS y elige tu app habitual (por ejemplo, Mensajes).")
                    .setPositiveButton("Entendido", null)
                    .show();
        }
    }

    private void refreshSimOptions() {
        List<SmsSender.SimOption> nextOptions = SmsSender.getActiveSims(this);
        if (!simOptionsChanged(simOptions, nextOptions)) {
            return;
        }

        int previousSelection = selectedSimId;
        simOptions.clear();
        simOptions.addAll(nextOptions);

        ArrayAdapter<SmsSender.SimOption> adapter = new ArrayAdapter<SmsSender.SimOption>(
                this,
                android.R.layout.simple_spinner_item,
                simOptions);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerSim.setAdapter(adapter);

        int idxToSelect = 0;
        if (previousSelection != -1) {
            for (int i = 0; i < simOptions.size(); i++) {
                if (simOptions.get(i).getSubscriptionId() == previousSelection) {
                    idxToSelect = i;
                    break;
                }
            }
        } else if (simOptions.size() == 2) {
            // Solo hay 1 SIM física activa: la preseleccionamos automáticamente
            idxToSelect = 1;
        }
        spinnerSim.setSelection(idxToSelect);
        selectedSimId = simOptions.get(idxToSelect).getSubscriptionId();
    }

    private static boolean simOptionsChanged(
            List<SmsSender.SimOption> current,
            List<SmsSender.SimOption> next) {
        if (current.size() != next.size()) {
            return true;
        }
        for (int i = 0; i < current.size(); i++) {
            SmsSender.SimOption a = current.get(i);
            SmsSender.SimOption b = next.get(i);
            if (a.getSubscriptionId() != b.getSubscriptionId()
                    || !a.getLabel().equals(b.getLabel())) {
                return true;
            }
        }
        return false;
    }

    private void updateTestCounter() {
        String text = inputTestMessage.getText() != null ? inputTestMessage.getText().toString() : "";
        if (text.isEmpty()) {
            txtTestCounter.setText("0 caracteres · 1 SMS");
            return;
        }
        int[] stats = SmsMessage.calculateLength(text, false);
        int parts = stats != null && stats.length > 0 ? Math.max(1, stats[0]) : 1;
        txtTestCounter.setText(text.length() + " caracteres · " + parts + " SMS");
    }

    private void updateDrawTemplateCounter() {
        if (txtDrawTemplateCounter == null || inputDrawTemplate == null) {
            return;
        }
        String tpl = inputDrawTemplate.getText() != null ? inputDrawTemplate.getText().toString().trim() : "";
        if (tpl.isEmpty()) {
            txtDrawTemplateCounter.setText("La plantilla no puede estar vacía.");
            txtDrawTemplateCounter.setTextColor(getColor(R.color.error_text));
            return;
        }
        String longestA = "Christopher";
        String longestB = "Participante";
        if (participants.size() >= 2) {
            String first = "";
            String second = "";
            for (int i = 0; i < participants.size(); i++) {
                String n = participants.get(i).getName().trim();
                if (n.length() >= first.length()) {
                    second = first;
                    first = n;
                } else if (n.length() > second.length()) {
                    second = n;
                }
            }
            if (!first.isEmpty()) {
                longestA = first;
            }
            if (!second.isEmpty()) {
                longestB = second;
            }
        } else if (participants.size() == 1) {
            longestA = participants.get(0).getName().trim();
        }
        String sample = tpl.replace("{nombre}", longestA).replace("{asignado}", longestB);
        int[] stats = SmsMessage.calculateLength(sample, false);
        int parts = stats != null && stats.length > 0 ? Math.max(1, stats[0]) : 1;
        String label = "Estimado por persona: " + sample.length() + " caracteres · " + parts + " SMS";
        if (parts > 1) {
            label += " (acorta el texto o quita tildes para enviar en 1 solo SMS)";
            txtDrawTemplateCounter.setTextColor(getColor(R.color.notice_text));
        } else {
            txtDrawTemplateCounter.setTextColor(getColor(R.color.text_secondary));
        }
        txtDrawTemplateCounter.setText(label);
    }

    private void sendSingleTestSms() {
        if (testSending) {
            return;
        }
        if (!SmsRoleHelper.isDefaultSmsApp(this)) {
            txtTestStatus.setTextColor(getColor(R.color.error_text));
            txtTestStatus.setText("Activa primero el rol SMS temporal arriba para poder enviar sin historial.");
            return;
        }

        String rawPhone = inputTestPhone.getText() != null ? inputTestPhone.getText().toString() : "";
        String rawMsg = inputTestMessage.getText() != null ? inputTestMessage.getText().toString().trim() : "";

        String normalizedPhone;
        try {
            normalizedPhone = PhoneNormalizer.normalize(rawPhone);
        } catch (IllegalArgumentException e) {
            txtTestStatus.setTextColor(getColor(R.color.error_text));
            txtTestStatus.setText(e.getMessage());
            return;
        }

        if (rawMsg.isEmpty()) {
            txtTestStatus.setTextColor(getColor(R.color.error_text));
            txtTestStatus.setText("Escribe el mensaje de prueba.");
            return;
        }

        if (activeTestSendId != null) {
            SmsStatusBus.getInstance().cancel(activeTestSendId);
        }

        String sendId = "test-" + UUID.randomUUID().toString();
        activeTestSendId = sendId;
        lastTestPhone = normalizedPhone;
        testSending = true;
        testState = ROW_SENDING;
        updateKeepScreenOn();
        refreshRoleState();
        txtTestStatus.setTextColor(getColor(R.color.text_primary));
        txtTestStatus.setText("Enviando SMS de prueba a " + normalizedPhone + "…");

        try {
            SmsSender.SendReceipt receipt = SmsSender.sendSms(
                    this, sendId, normalizedPhone, rawMsg, selectedSimId);
            txtTestStatus.setText(
                    "Enviando por " + receipt.getSimLabel() + " (" + receipt.getPartCount()
                            + " SMS) a " + normalizedPhone + "…\nEsperando confirmación de tu operadora (hasta 60 s).");
            handler.removeCallbacks(testTimeoutRunnable);
            handler.postDelayed(testTimeoutRunnable, SMS_SEND_TIMEOUT_MS);
        } catch (Exception e) {
            handler.removeCallbacks(testTimeoutRunnable);
            testSending = false;
            testState = ROW_FAILED;
            activeTestSendId = null;
            updateKeepScreenOn();
            refreshRoleState();
            txtTestStatus.setTextColor(getColor(R.color.error_text));
            txtTestStatus.setText("✗ No se pudo enviar: " + e.getMessage());
        }
    }

    private void sweepHistoryNow() {
        if (!SmsRoleHelper.isDefaultSmsApp(this)) {
            txtTestStatus.setTextColor(getColor(R.color.error_text));
            txtTestStatus.setText("Para verificar o limpiar el historial debes tener activo el rol SMS temporal.");
            return;
        }
        int removed = SmsHistoryCleaner.getInstance().sweep(this);
        txtTestStatus.setTextColor(getColor(R.color.text_primary));
        txtTestStatus.setText(
                "Revisión completada: " + removed + " registro(s) eliminado(s) del historial local.\n"
                        + "(0 significa que Android ya evitó guardarlo en el historial.)");
    }

    private void clearTestFields() {
        if (testSending) {
            return;
        }
        if (activeTestSendId != null) {
            SmsStatusBus.getInstance().cancel(activeTestSendId);
        }
        handler.removeCallbacks(testTimeoutRunnable);
        inputTestPhone.setText("");
        inputTestMessage.setText("");
        activeTestSendId = null;
        lastTestPhone = null;
        testState = ROW_PENDING;
        txtTestStatus.setTextColor(getColor(R.color.text_primary));
        txtTestStatus.setText(SmsRoleHelper.isDefaultSmsApp(this)
                ? "Campos limpiados. Rol SMS activo y listo para probar."
                : getString(R.string.status_idle));
    }

    // --- Tab 2: Secret Santa Draw ---

    private void addSingleParticipant() {
        if (drawRunning) {
            return;
        }
        String name = inputPartName.getText() != null ? inputPartName.getText().toString().trim() : "";
        String rawPhone = inputPartPhone.getText() != null ? inputPartPhone.getText().toString() : "";

        if (name.isEmpty()) {
            txtDrawStatus.setText("Escribe el nombre del participante.");
            return;
        }
        String normalizedPhone;
        try {
            normalizedPhone = PhoneNormalizer.normalize(rawPhone);
        } catch (IllegalArgumentException e) {
            txtDrawStatus.setText(e.getMessage());
            return;
        }

        String dupError = checkDuplicateAgainstExisting(name, normalizedPhone);
        if (dupError != null) {
            txtDrawStatus.setText(dupError);
            return;
        }

        participants.add(new Participant(UUID.randomUUID().toString(), name, normalizedPhone));
        inputPartName.setText("");
        inputPartPhone.setText("");
        refreshParticipantsUi();
        txtDrawStatus.setText("Participante agregado. Total: " + participants.size() + ".");
    }

    private void importBulkParticipants() {
        if (drawRunning) {
            return;
        }
        String bulkText = inputBulkList.getText() != null ? inputBulkList.getText().toString() : "";
        List<Participant> parsed;
        try {
            parsed = SecretSantaDraw.parseBulkList(bulkText);
        } catch (IllegalArgumentException e) {
            txtDrawStatus.setText(e.getMessage());
            return;
        }

        List<Participant> combined = new ArrayList<Participant>(participants);
        combined.addAll(parsed);
        try {
            SecretSantaDraw.validateParticipants(combined.size() < 3 ? padDummyOrValidatePairs(combined) : combined);
        } catch (IllegalArgumentException e) {
            txtDrawStatus.setText(e.getMessage());
            return;
        }

        participants.addAll(parsed);
        inputBulkList.setText("");
        bulkPanel.setVisibility(View.GONE);
        refreshParticipantsUi();
        txtDrawStatus.setText("Se importaron " + parsed.size() + " participantes. Total: " + participants.size() + ".");
    }

    private static List<Participant> padDummyOrValidatePairs(List<Participant> current) {
        // Allows validating uniqueness even if total count is 1 or 2 during incremental bulk import
        List<Participant> copy = new ArrayList<Participant>(current);
        int idx = 1;
        while (copy.size() < 3) {
            copy.add(new Participant("__tmp_" + idx, "__tmp_name_" + idx, "+5916000000" + idx));
            idx++;
        }
        return copy;
    }

    private String checkDuplicateAgainstExisting(String name, String normalizedPhone) {
        String lowerName = name.toLowerCase(Locale.ROOT);
        for (int i = 0; i < participants.size(); i++) {
            Participant p = participants.get(i);
            if (p.getName().trim().toLowerCase(Locale.ROOT).equals(lowerName)) {
                return "Ya existe un participante llamado " + p.getName() + ".";
            }
            if (p.getPhone().equals(normalizedPhone)) {
                return "El celular " + normalizedPhone + " ya pertenece a " + p.getName() + ".";
            }
        }
        return null;
    }

    private void refreshParticipantsUi() {
        txtParticipantsHeader.setText("Participantes (" + participants.size() + ")");
        participantsContainer.removeAllViews();

        for (int i = 0; i < participants.size(); i++) {
            final Participant p = participants.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundResource(R.drawable.bg_input);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = dp(8);
            row.setLayoutParams(rowLp);
            row.setPadding(dp(12), dp(8), dp(8), dp(8));

            TextView label = new TextView(this);
            label.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            label.setText(p.getName() + " · " + p.getPhone());
            label.setTextColor(getColor(R.color.text_primary));
            label.setTextSize(14f);

            Button removeBtn = new Button(this);
            removeBtn.setText("✕");
            removeBtn.setTextColor(getColor(R.color.error_text));
            removeBtn.setBackgroundColor(0x00000000);
            removeBtn.setMinWidth(dp(40));
            removeBtn.setMinHeight(dp(40));
            removeBtn.setEnabled(!drawRunning);
            removeBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    removeParticipant(p.getId());
                }
            });

            row.addView(label);
            row.addView(removeBtn);
            participantsContainer.addView(row);
        }

        refreshExclusionSpinners();
        refreshExclusionsUi();
        updateDrawTemplateCounter();
        updateDrawControlsEnabled(SmsRoleHelper.isDefaultSmsApp(this));
    }

    private void removeParticipant(String participantId) {
        if (drawRunning) {
            return;
        }
        for (int i = participants.size() - 1; i >= 0; i--) {
            if (participants.get(i).getId().equals(participantId)) {
                participants.remove(i);
            }
        }
        for (int i = exclusions.size() - 1; i >= 0; i--) {
            Exclusion ex = exclusions.get(i);
            if (ex.getGiverId().equals(participantId) || ex.getReceiverId().equals(participantId)) {
                exclusions.remove(i);
            }
        }
        refreshParticipantsUi();
    }

    private void refreshExclusionSpinners() {
        List<String> names = new ArrayList<String>();
        for (int i = 0; i < participants.size(); i++) {
            names.add(participants.get(i).getName());
        }
        if (names.isEmpty()) {
            names.add("Agrega participantes primero");
        }
        ArrayAdapter<String> giverAdapter = new ArrayAdapter<String>(
                this, android.R.layout.simple_spinner_item, names);
        giverAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerExclGiver.setAdapter(giverAdapter);

        ArrayAdapter<String> receiverAdapter = new ArrayAdapter<String>(
                this, android.R.layout.simple_spinner_item, names);
        receiverAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerExclReceiver.setAdapter(receiverAdapter);

        if (participants.size() >= 2) {
            spinnerExclReceiver.setSelection(1);
        }
    }

    private void addSelectedExclusion() {
        if (drawRunning) {
            return;
        }
        if (participants.size() < 2) {
            txtDrawStatus.setText("Necesitas al menos 2 participantes para agregar una restricción.");
            return;
        }
        int gPos = spinnerExclGiver.getSelectedItemPosition();
        int rPos = spinnerExclReceiver.getSelectedItemPosition();
        if (gPos < 0 || rPos < 0 || gPos >= participants.size() || rPos >= participants.size()) {
            return;
        }
        Participant giver = participants.get(gPos);
        Participant receiver = participants.get(rPos);
        if (giver.getId().equals(receiver.getId())) {
            txtDrawStatus.setText("Nadie puede regalarse a sí mismo; elige dos personas distintas.");
            return;
        }

        addExclusionIfNew(giver.getId(), receiver.getId());
        if (chkExclBoth.isChecked()) {
            addExclusionIfNew(receiver.getId(), giver.getId());
        }
        refreshExclusionsUi();
    }

    private void addExclusionIfNew(String giverId, String receiverId) {
        for (int i = 0; i < exclusions.size(); i++) {
            Exclusion ex = exclusions.get(i);
            if (ex.getGiverId().equals(giverId) && ex.getReceiverId().equals(receiverId)) {
                return;
            }
        }
        exclusions.add(new Exclusion(giverId, receiverId));
    }

    private void refreshExclusionsUi() {
        exclusionsContainer.removeAllViews();
        for (int i = 0; i < exclusions.size(); i++) {
            final int index = i;
            Exclusion ex = exclusions.get(i);
            Participant g = findParticipantById(ex.getGiverId());
            Participant r = findParticipantById(ex.getReceiverId());
            if (g == null || r == null) {
                continue;
            }
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundResource(R.drawable.bg_input);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(6);
            row.setLayoutParams(lp);
            row.setPadding(dp(12), dp(6), dp(8), dp(6));

            TextView txt = new TextView(this);
            txt.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            txt.setText(g.getName() + " no puede regalar a " + r.getName());
            txt.setTextColor(getColor(R.color.text_secondary));
            txt.setTextSize(13f);

            Button removeBtn = new Button(this);
            removeBtn.setText("✕");
            removeBtn.setTextColor(getColor(R.color.error_text));
            removeBtn.setBackgroundColor(0x00000000);
            removeBtn.setMinWidth(dp(36));
            removeBtn.setMinHeight(dp(36));
            removeBtn.setEnabled(!drawRunning);
            removeBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!drawRunning && index >= 0 && index < exclusions.size()) {
                        exclusions.remove(index);
                        refreshExclusionsUi();
                    }
                }
            });

            row.addView(txt);
            row.addView(removeBtn);
            exclusionsContainer.addView(row);
        }
    }

    private Participant findParticipantById(String id) {
        for (int i = 0; i < participants.size(); i++) {
            if (participants.get(i).getId().equals(id)) {
                return participants.get(i);
            }
        }
        return null;
    }

    private void promptAndStartDraw() {
        if (drawRunning) {
            return;
        }
        if (!SmsRoleHelper.isDefaultSmsApp(this)) {
            txtDrawStatus.setText("Activa primero el rol SMS temporal arriba para enviar el sorteo sin historial.");
            return;
        }
        final String template = inputDrawTemplate.getText() != null
                ? inputDrawTemplate.getText().toString()
                : "";
        try {
            SecretSantaDraw.validateParticipants(participants);
            // Dry-run assignment & message rendering before confirming
            List<Assignment> testAssignments = SecretSantaDraw.generateAssignments(participants, exclusions, secureRandom);
            SecretSantaDraw.renderMessage(template, testAssignments.get(0).getGiver(), testAssignments.get(0).getReceiver());
        } catch (IllegalArgumentException e) {
            txtDrawStatus.setText(e.getMessage());
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle("Confirmar sorteo y envío")
                .setMessage("Se sortearán " + participants.size() + " participantes al azar y se enviará 1 SMS a cada uno.\n\n"
                        + "Los emparejamientos NO se mostrarán en pantalla ni quedarán en el historial SMS del teléfono.")
                .setPositiveButton("Sortear y enviar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        executeDrawAndSend(template);
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void executeDrawAndSend(String template) {
        if (!SmsRoleHelper.isDefaultSmsApp(this)) {
            txtDrawStatus.setText("El rol SMS temporal ya no está activo. Actívalo antes de enviar.");
            return;
        }

        List<Assignment> assignments;
        try {
            assignments = SecretSantaDraw.generateAssignments(participants, exclusions, secureRandom);
        } catch (IllegalArgumentException e) {
            txtDrawStatus.setText(e.getMessage());
            return;
        }

        for (int i = 0; i < drawRows.size(); i++) {
            DrawRowState oldRow = drawRows.get(i);
            cancelRowTimeout(oldRow);
            if (oldRow.sendId != null) {
                SmsStatusBus.getInstance().cancel(oldRow.sendId);
            }
        }
        drawRows.clear();
        drawResultsContainer.removeAllViews();

        for (int i = 0; i < assignments.size(); i++) {
            Assignment a = assignments.get(i);
            String body = SecretSantaDraw.renderMessage(template, a.getGiver(), a.getReceiver());
            String sendId = "draw-" + UUID.randomUUID().toString();
            DrawRowState row = new DrawRowState(a.getGiver(), sendId, body);
            drawRows.add(row);
            addDrawResultRowView(row);
        }
        // Soltamos referencias a Assignment para no conservar relaciones en memoria
        assignments.clear();

        drawRunning = true;
        drawActiveIndex = 0;
        updateKeepScreenOn();
        refreshParticipantsUi();
        txtDrawStatus.setText("Sorteo generado en memoria. Iniciando envío 1/" + drawRows.size() + "…");
        dispatchCurrentDrawSms();
    }

    private void addDrawResultRowView(final DrawRowState row) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackgroundResource(R.drawable.bg_input);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        box.setLayoutParams(lp);
        box.setPadding(dp(12), dp(10), dp(10), dp(10));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView nameView = new TextView(this);
        nameView.setText(row.giver.getName() + " (" + row.giver.getPhone() + ")");
        nameView.setTextColor(getColor(R.color.text_primary));
        nameView.setTextSize(14f);

        TextView statusView = new TextView(this);
        statusView.setText(row.statusText);
        statusView.setTextColor(getColor(R.color.text_secondary));
        statusView.setTextSize(12f);

        textCol.addView(nameView);
        textCol.addView(statusView);

        Button retryBtn = new Button(this);
        retryBtn.setText("Reintentar");
        retryBtn.setBackgroundResource(R.drawable.bg_btn_secondary);
        retryBtn.setTextColor(getColor(R.color.btn_secondary_text));
        retryBtn.setTextSize(12f);
        retryBtn.setAllCaps(false);
        retryBtn.setVisibility(View.GONE);
        retryBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onRetryButtonClicked(row);
            }
        });

        row.statusView = statusView;
        row.retryButton = retryBtn;

        box.addView(textCol);
        box.addView(retryBtn);
        drawResultsContainer.addView(box);
    }

    private void onRetryButtonClicked(final DrawRowState row) {
        if (row.state == ROW_FAILED) {
            executeRowRetry(row);
        } else if (row.state == ROW_UNCONFIRMED) {
            new AlertDialog.Builder(this)
                    .setTitle("Posible envío duplicado")
                    .setMessage("Tu teléfono ya entregó este SMS a la operadora y aún podría haberse enviado.\n\n"
                            + "Si lo reenvías sin confirmar antes con " + row.giver.getName()
                            + ", podría llegarle dos veces y cobrarse otro SMS (Bs. 0,20).\n\n"
                            + "¿Seguro que deseas reenviarlo?")
                    .setPositiveButton("Sí, reenviar ahora", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            if (row.state == ROW_UNCONFIRMED) {
                                executeRowRetry(row);
                            }
                        }
                    })
                    .setNegativeButton("Cancelar", null)
                    .show();
        }
    }

    private void dispatchCurrentDrawSms() {
        if (!drawRunning || drawActiveIndex < 0 || drawActiveIndex >= drawRows.size()) {
            finishDrawQueue();
            return;
        }

        final int rowIndex = drawActiveIndex;
        final DrawRowState row = drawRows.get(rowIndex);
        row.state = ROW_SENDING;
        updateKeepScreenOn();
        updateRowUi(row, "Enviando…");

        try {
            SmsSender.SendReceipt receipt = SmsSender.sendSms(
                    this, row.sendId, row.giver.getPhone(), row.preparedMessage, selectedSimId);
            updateRowUi(row, "Enviando por " + receipt.getSimLabel() + " (" + receipt.getPartCount()
                    + " SMS)… esperando confirmación de la red");
            armRowTimeout(row, rowIndex);
            updateDrawSummaryStatus(-1);
        } catch (Exception e) {
            cancelRowTimeout(row);
            row.state = ROW_FAILED;
            updateKeepScreenOn();
            updateRowUi(row, "✗ No enviado: " + e.getMessage());
            updateDrawSummaryStatus(-1);
            scheduleNextDrawStep();
        }
    }

    private void armRowTimeout(final DrawRowState row, final int rowIndex) {
        cancelRowTimeout(row);
        if (row.state != ROW_SENDING) {
            return;
        }
        row.timeoutRunnable = new Runnable() {
            @Override
            public void run() {
                if (row.state != ROW_SENDING) {
                    return;
                }
                row.state = ROW_UNCONFIRMED;
                row.timeoutRunnable = null;
                updateRowUi(row,
                        "⏳ Enviado al teléfono — la red aún no confirma (60 s). Si llega la confirmación se actualizará solo. No reenvíes sin consultar antes para evitar doble cobro.");
                updateKeepScreenOn();
                updateDrawSummaryStatus(-1);
                if (drawRunning && drawActiveIndex == rowIndex) {
                    scheduleNextDrawStep();
                } else if (!drawRunning && allDrawRowsResolved()) {
                    handler.removeCallbacks(cleanupSweepRunnable);
                    handler.postDelayed(cleanupSweepRunnable, CLEANUP_DELAY_MS);
                }
            }
        };
        handler.postDelayed(row.timeoutRunnable, SMS_SEND_TIMEOUT_MS);
    }

    private void cancelRowTimeout(DrawRowState row) {
        if (row != null && row.timeoutRunnable != null) {
            handler.removeCallbacks(row.timeoutRunnable);
            row.timeoutRunnable = null;
        }
    }

    private void scheduleNextDrawStep() {
        drawActiveIndex++;
        if (drawActiveIndex < drawRows.size()) {
            handler.removeCallbacks(drawDispatchRunnable);
            handler.postDelayed(drawDispatchRunnable, DRAW_SEND_INTERVAL_MS);
        } else {
            finishDrawQueue();
        }
    }

    private void finishDrawQueue() {
        drawRunning = false;
        drawActiveIndex = -1;
        updateKeepScreenOn();
        refreshParticipantsUi();
        updateDrawSummaryStatus(-1);
        handler.removeCallbacks(cleanupSweepRunnable);
        handler.postDelayed(cleanupSweepRunnable, CLEANUP_DELAY_MS);
    }

    private boolean allDrawRowsResolved() {
        for (int i = 0; i < drawRows.size(); i++) {
            int st = drawRows.get(i).state;
            if (st == ROW_PENDING || st == ROW_SENDING) {
                return false;
            }
        }
        return !drawRows.isEmpty();
    }

    private void executeRowRetry(DrawRowState row) {
        if ((row.state != ROW_FAILED && row.state != ROW_UNCONFIRMED) || row.preparedMessage == null) {
            return;
        }
        if (!SmsRoleHelper.isDefaultSmsApp(this)) {
            txtDrawStatus.setText("Activa el rol SMS temporal arriba antes de reintentar.");
            return;
        }
        cancelRowTimeout(row);
        if (row.sendId != null) {
            SmsStatusBus.getInstance().cancel(row.sendId);
        }
        row.sendId = "draw-" + UUID.randomUUID().toString();
        row.state = ROW_SENDING;
        updateKeepScreenOn();
        updateRowUi(row, "Reintentando…");

        int rowIndex = drawRows.indexOf(row);
        try {
            SmsSender.SendReceipt receipt = SmsSender.sendSms(
                    this, row.sendId, row.giver.getPhone(), row.preparedMessage, selectedSimId);
            updateRowUi(row, "Reintentando por " + receipt.getSimLabel() + " (" + receipt.getPartCount()
                    + " SMS)… esperando confirmación de la red");
            armRowTimeout(row, rowIndex);
        } catch (Exception e) {
            cancelRowTimeout(row);
            row.state = ROW_FAILED;
            updateKeepScreenOn();
            updateRowUi(row, "✗ No enviado: " + e.getMessage());
        }
        updateDrawSummaryStatus(-1);
    }

    private void updateRowUi(DrawRowState row, String text) {
        row.statusText = text;
        if (row.statusView != null) {
            row.statusView.setText(text);
            int colorRes;
            if (row.state == ROW_CONFIRMED) {
                colorRes = R.color.btn_primary;
            } else if (row.state == ROW_UNCONFIRMED) {
                colorRes = R.color.notice_text;
            } else if (row.state == ROW_FAILED) {
                colorRes = R.color.error_text;
            } else {
                colorRes = R.color.text_secondary;
            }
            row.statusView.setTextColor(getColor(colorRes));
        }
        if (row.retryButton != null) {
            if (row.state == ROW_UNCONFIRMED) {
                row.retryButton.setText("Reenviar…");
                row.retryButton.setVisibility(View.VISIBLE);
            } else if (row.state == ROW_FAILED) {
                row.retryButton.setText("Reintentar");
                row.retryButton.setVisibility(View.VISIBLE);
            } else {
                row.retryButton.setVisibility(View.GONE);
            }
        }
    }

    private void updateDrawSummaryStatus(int sweptCount) {
        if (drawRows.isEmpty()) {
            txtDrawStatus.setText(participants.size() < 3
                    ? "Agrega al menos 3 participantes para sortear."
                    : "Listo para sortear entre " + participants.size() + " participantes.");
            return;
        }
        int confirmed = 0;
        int unconfirmed = 0;
        int failed = 0;
        int inProgress = 0;
        for (int i = 0; i < drawRows.size(); i++) {
            int st = drawRows.get(i).state;
            if (st == ROW_CONFIRMED) {
                confirmed++;
            } else if (st == ROW_UNCONFIRMED) {
                unconfirmed++;
            } else if (st == ROW_FAILED) {
                failed++;
            } else {
                inProgress++;
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append(drawRunning ? "Enviando sorteo… " : "Sorteo procesado: ");
        sb.append(confirmed).append("/").append(drawRows.size()).append(" confirmados");
        if (unconfirmed > 0) {
            sb.append(", ").append(unconfirmed).append(" sin confirmar aún");
        }
        if (failed > 0) {
            sb.append(", ").append(failed).append(" con error");
        }
        if (inProgress > 0) {
            sb.append(", ").append(inProgress).append(" en curso");
        }
        sb.append(".");
        if (!drawRunning && inProgress == 0) {
            if (failed == 0 && unconfirmed == 0) {
                sb.append("\nTodos los SMS fueron confirmados por la red sin quedar en el historial local.");
                if (sweptCount >= 0) {
                    sb.append(" (Limpieza adicional: ").append(sweptCount).append(").");
                }
                sb.append("\nYa puedes limpiar la memoria o restaurar tu app de SMS normal.");
            } else if (unconfirmed > 0 && failed == 0) {
                sb.append("\nLos SMS pendientes ya fueron entregados al teléfono; espera confirmación de la red o consulta con el participante antes de usar \"Reenviar…\".");
            } else if (failed > 0) {
                sb.append("\nLos marcados con error NO se enviaron: puedes usar \"Reintentar\" con seguridad.");
            }
        }
        txtDrawStatus.setText(sb.toString());
    }

    private void clearDrawWithConfirmIfActive() {
        if (drawRunning) {
            txtDrawStatus.setText("Espera unos segundos a que termine la cola actual de envíos.");
            return;
        }
        for (int i = 0; i < drawRows.size(); i++) {
            cancelRowTimeout(drawRows.get(i));
        }
        wipeDrawMessagesFromMemory();
        drawRows.clear();
        drawResultsContainer.removeAllViews();
        SmsHistoryCleaner.getInstance().clearSession();
        SmsStatusBus.getInstance().clear();
        updateKeepScreenOn();
        txtDrawStatus.setText("Sorteo y registros temporales eliminados de la memoria.");
    }

    private void wipeDrawMessagesFromMemory() {
        for (int i = 0; i < drawRows.size(); i++) {
            drawRows.get(i).preparedMessage = null;
        }
    }

    private void updateDrawControlsEnabled(boolean isDefaultSms) {
        boolean canEdit = !drawRunning;
        btnAddParticipant.setEnabled(canEdit);
        btnImportBulk.setEnabled(canEdit);
        btnAddExclusion.setEnabled(canEdit && participants.size() >= 2);
        inputPartName.setEnabled(canEdit);
        inputPartPhone.setEnabled(canEdit);
        inputBulkList.setEnabled(canEdit);
        inputDrawTemplate.setEnabled(canEdit);
        btnStartDraw.setEnabled(isDefaultSms && !drawRunning && participants.size() >= 3);
        btnClearDraw.setEnabled(!drawRunning);
    }

    // --- SmsStatusBus.Listener callbacks (main thread) ---

    @Override
    public void onSentResult(String sendId, boolean success, String errorMessage) {
        if (sendId.equals(activeTestSendId)) {
            if (testState == ROW_CONFIRMED) {
                return;
            }
            handler.removeCallbacks(testTimeoutRunnable);
            testSending = false;
            if (success) {
                testState = ROW_CONFIRMED;
                txtTestStatus.setTextColor(getColor(R.color.btn_primary));
                txtTestStatus.setText(
                        "✓ Confirmado por la red: el SMS salió correctamente (" + lastTestPhone
                                + ").\nVerificando que no quede copia en el historial…");
                handler.removeCallbacks(cleanupSweepRunnable);
                handler.postDelayed(cleanupSweepRunnable, CLEANUP_DELAY_MS);
            } else {
                testState = ROW_FAILED;
                txtTestStatus.setTextColor(getColor(R.color.error_text));
                txtTestStatus.setText("✗ No se envió (error confirmado): " + errorMessage);
            }
            updateKeepScreenOn();
            refreshRoleState();
            return;
        }

        for (int i = 0; i < drawRows.size(); i++) {
            DrawRowState row = drawRows.get(i);
            if (sendId.equals(row.sendId)) {
                cancelRowTimeout(row);
                if (row.state == ROW_CONFIRMED) {
                    return;
                }
                boolean shouldAdvanceQueue = (drawRunning && i == drawActiveIndex && row.state == ROW_SENDING);
                if (success) {
                    row.state = ROW_CONFIRMED;
                    // Cero spoilers: borramos el texto de memoria en cuanto salió
                    row.preparedMessage = null;
                    updateRowUi(row, "✓ Enviado (confirmado por la red)");
                } else {
                    row.state = ROW_FAILED;
                    updateRowUi(row, "✗ No enviado: " + errorMessage);
                }
                updateKeepScreenOn();
                updateDrawSummaryStatus(-1);
                if (shouldAdvanceQueue) {
                    scheduleNextDrawStep();
                } else if (!drawRunning && allDrawRowsResolved()) {
                    handler.removeCallbacks(cleanupSweepRunnable);
                    handler.postDelayed(cleanupSweepRunnable, CLEANUP_DELAY_MS);
                }
                return;
            }
        }
    }

    @Override
    public void onDeliveredResult(String sendId, boolean delivered) {
        if (!delivered) {
            return;
        }
        if (sendId.equals(activeTestSendId)) {
            String cur = txtTestStatus.getText().toString();
            if (!cur.contains("Entrega confirmada")) {
                txtTestStatus.setText(cur + "\n✓ Entrega confirmada por el dispositivo destinatario.");
            }
            return;
        }
        for (int i = 0; i < drawRows.size(); i++) {
            DrawRowState row = drawRows.get(i);
            if (sendId.equals(row.sendId) && row.state == ROW_CONFIRMED) {
                updateRowUi(row, "✓ Entregado");
                updateDrawSummaryStatus(-1);
                return;
            }
        }
    }

    private int dp(int value) {
        float density = getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }
}
