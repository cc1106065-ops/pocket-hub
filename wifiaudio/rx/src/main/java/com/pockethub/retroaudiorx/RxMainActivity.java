package com.pockethub.retroaudiorx;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

/**
 * RetroAudioRx v1.0.4 UI:
 * - Always keeps screen awake (FLAG_KEEP_SCREEN_ON) while open
 * - Traffic light (RED / YELLOW / GREEN) + live FxSound preset readout
 * - All FxSound 5-effect + 10-band EQ adjustments are managed from any transmitter & synced here
 */
public final class RxMainActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView lblState;
    private TextView lblDetail;
    private TextView lblFx;
    private TextView lblVol;
    private SeekBar seekVol;
    private Button btnToggle;
    private View lampRed;
    private View lampYellow;
    private View lampGreen;
    private AudioManager audioManager;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        AudioRxService.getFx(this);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        buildUi();
        if (!AudioRxService.isRunning()) {
            startService(new Intent(this, AudioRxService.class));
        }
        AudioRxService.setListener(new AudioRxService.StatusListener() {
            @Override
            public void onStatusUpdated(final String stateText, final String detailText, final int lightState, final String fxSummary) {
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        updateTrafficLight(lightState);
                        if (lblState != null) {
                            lblState.setText(stateText);
                            int c = (lightState == AudioRxService.LIGHT_GREEN) ? 0xFF34D399
                                    : (lightState == AudioRxService.LIGHT_YELLOW ? 0xFFFBBF24 : 0xFFF87171);
                            lblState.setTextColor(c);
                        }
                        if (lblDetail != null) lblDetail.setText(detailText);
                        if (lblFx != null) lblFx.setText(fxSummary);
                        updateToggleBtn();
                    }
                });
            }
        });
    }

    @Override
    protected void onDestroy() {
        AudioRxService.setListener(null);
        super.onDestroy();
    }

    private GradientDrawable circleBg(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    private void updateTrafficLight(int lightState) {
        if (lampRed == null) return;
        lampRed.setBackgroundDrawable(circleBg(lightState == AudioRxService.LIGHT_RED ? 0xFFEF4444 : 0xFF3B1519));
        lampYellow.setBackgroundDrawable(circleBg(lightState == AudioRxService.LIGHT_YELLOW ? 0xFFFACC15 : 0xFF3B3314));
        lampGreen.setBackgroundDrawable(circleBg(lightState == AudioRxService.LIGHT_GREEN ? 0xFF22C55E : 0xFF143523));
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0B1220);
        root.setPadding(14, 14, 14, 14);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("小破手机无损音响 v1.0.4");
        title.setTextColor(0xFFF8FAFC);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        title.getPaint().setFakeBoldText(true);
        topRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout tlBox = new LinearLayout(this);
        tlBox.setOrientation(LinearLayout.HORIZONTAL);
        tlBox.setGravity(Gravity.CENTER_VERTICAL);
        tlBox.setBackgroundColor(0xFF1E293B);
        tlBox.setPadding(8, 5, 8, 5);
        lampRed = makeLamp();
        lampYellow = makeLamp();
        lampGreen = makeLamp();
        LinearLayout.LayoutParams lpLamp = new LinearLayout.LayoutParams(18, 18);
        lpLamp.setMargins(3, 0, 3, 0);
        tlBox.addView(lampRed, lpLamp);
        tlBox.addView(lampYellow, lpLamp);
        tlBox.addView(lampGreen, lpLamp);
        topRow.addView(tlBox);
        root.addView(topRow);

        lblState = new TextView(this);
        lblState.setText("正在启动无损音频监听...");
        lblState.setTextColor(0xFFFBBF24);
        lblState.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        lblState.setPadding(0, 10, 0, 3);
        root.addView(lblState);

        lblDetail = new TextView(this);
        lblDetail.setText("本机 IP: " + AudioRxService.getLocalIp(this) + " | 同步/OTA:" + AudioRxService.OTA_HTTP_PORT);
        lblDetail.setTextColor(0xFF94A3B8);
        lblDetail.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        lblDetail.setPadding(0, 0, 0, 8);
        root.addView(lblDetail);

        lblFx = new TextView(this);
        lblFx.setText(AudioRxService.getFx(this).getSummaryText());
        lblFx.setTextColor(0xFFFB7185);
        lblFx.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        lblFx.setBackgroundColor(0xFF161D2E);
        lblFx.setPadding(10, 8, 10, 8);
        LinearLayout.LayoutParams fxLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fxLp.bottomMargin = 12;
        root.addView(lblFx, fxLp);

        int maxVol = audioManager != null ? audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) : 15;
        int curVol = audioManager != null ? audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) : maxVol;

        lblVol = new TextView(this);
        lblVol.setText("3.5mm 硬件输出音量：" + curVol + "/" + maxVol + "（建议 14/15）");
        lblVol.setTextColor(0xFFE2E8F0);
        lblVol.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        root.addView(lblVol);

        seekVol = new SeekBar(this);
        seekVol.setMax(maxVol);
        seekVol.setProgress(curVol);
        seekVol.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser && audioManager != null) {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0);
                }
                lblVol.setText("3.5mm 硬件输出音量：" + progress + "/" + sb.getMax() + "（建议 14/15）");
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        LinearLayout.LayoutParams skLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        skLp.setMargins(0, 4, 0, 14);
        root.addView(seekVol, skLp);

        LinearLayout actRow = new LinearLayout(this);
        actRow.setOrientation(LinearLayout.HORIZONTAL);

        btnToggle = new Button(this);
        btnToggle.setTextColor(0xFFFFFFFF);
        btnToggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        btnToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (AudioRxService.isRunning()) {
                    stopService(new Intent(RxMainActivity.this, AudioRxService.class));
                } else {
                    startService(new Intent(RxMainActivity.this, AudioRxService.class));
                }
                ui.postDelayed(new Runnable() {
                    @Override public void run() { updateToggleBtn(); }
                }, 250L);
            }
        });
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.rightMargin = 6;
        actRow.addView(btnToggle, tLp);

        Button btnOta = new Button(this);
        btnOta.setText("免SD卡OTA");
        btnOta.setTextColor(0xFFFFFFFF);
        btnOta.setBackgroundColor(0xFF0284C7);
        btnOta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        btnOta.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String ip = AudioRxService.getLocalIp(RxMainActivity.this);
                Toast.makeText(RxMainActivity.this,
                        "免SD卡更新已就绪！\nhttp://" + ip + ":" + AudioRxService.OTA_HTTP_PORT,
                        Toast.LENGTH_LONG).show();
            }
        });
        actRow.addView(btnOta, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(actRow);

        TextView tip = new TextView(this);
        tip.setText("本界面已锁定常亮不锁屏。FxSound 5大效果 + 10段EQ + TV/Movies双预设均由任意发射端实时统一调节，所有设备1秒内自动同步。");
        tip.setTextColor(0xFF64748B);
        tip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tip.setPadding(0, 14, 0, 0);
        root.addView(tip);

        setContentView(root);
        updateToggleBtn();
        updateTrafficLight(AudioRxService.isRunning() ? AudioRxService.LIGHT_YELLOW : AudioRxService.LIGHT_RED);
    }

    private View makeLamp() {
        View v = new View(this);
        v.setBackgroundDrawable(circleBg(0xFF334155));
        return v;
    }

    private void updateToggleBtn() {
        if (btnToggle == null) return;
        boolean on = AudioRxService.isRunning();
        btnToggle.setText(on ? "停止接收" : "开启接收");
        btnToggle.setBackgroundColor(on ? 0xFFDC2626 : 0xFF059669);
    }
}
