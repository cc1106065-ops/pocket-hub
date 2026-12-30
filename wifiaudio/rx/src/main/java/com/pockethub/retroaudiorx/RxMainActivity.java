package com.pockethub.retroaudiorx;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

public final class RxMainActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView lblState;
    private TextView lblDetail;
    private TextView lblVol;
    private SeekBar seekVol;
    private Button btnToggle;
    private AudioManager audioManager;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        buildUi();
        if (!AudioRxService.isRunning()) {
            startService(new Intent(this, AudioRxService.class));
        }
        AudioRxService.setListener(new AudioRxService.StatusListener() {
            @Override
            public void onStatusUpdated(final String stateText, final String detailText, final boolean streaming) {
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (lblState != null) {
                            lblState.setText(stateText);
                            lblState.setTextColor(streaming ? 0xFF34D399 : 0xFF38BDF8);
                        }
                        if (lblDetail != null) lblDetail.setText(detailText);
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

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0B1220);
        root.setPadding(16, 18, 16, 16);

        TextView title = new TextView(this);
        title.setText("小破手机 · 无损无线音响接收端 v1.0.0");
        title.setTextColor(0xFFF8FAFC);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        title.getPaint().setFakeBoldText(true);
        root.addView(title);

        lblState = new TextView(this);
        lblState.setText("正在启动无损音频监听...");
        lblState.setTextColor(0xFF38BDF8);
        lblState.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        lblState.setPadding(0, 14, 0, 4);
        root.addView(lblState);

        lblDetail = new TextView(this);
        lblDetail.setText("本机 IP: " + AudioRxService.getLocalIp(this));
        lblDetail.setTextColor(0xFF94A3B8);
        lblDetail.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        lblDetail.setPadding(0, 0, 0, 16);
        root.addView(lblDetail);

        int maxVol = audioManager != null ? audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) : 15;
        int curVol = audioManager != null ? audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) : maxVol;

        lblVol = new TextView(this);
        lblVol.setText("3.5mm 硬件输出音量：" + curVol + " / " + maxVol + "（建议拉满，用音响旋钮调）");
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
                lblVol.setText("3.5mm 硬件输出音量：" + progress + " / " + sb.getMax());
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        LinearLayout.LayoutParams skLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        skLp.setMargins(0, 6, 0, 18);
        root.addView(seekVol, skLp);

        btnToggle = new Button(this);
        btnToggle.setTextColor(0xFFFFFFFF);
        btnToggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        btnToggle.setPadding(12, 14, 12, 14);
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
        root.addView(btnToggle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tip = new TextView(this);
        tip.setText("提示：插上 3.5mm 音响线即可直接按电源键息屏，后台会自动保活持续出声（原装 Linear PCM 无压缩直出）。");
        tip.setTextColor(0xFF64748B);
        tip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tip.setPadding(0, 16, 0, 0);
        tip.setGravity(Gravity.LEFT);
        root.addView(tip);

        setContentView(root);
        updateToggleBtn();
    }

    private void updateToggleBtn() {
        if (btnToggle == null) return;
        boolean on = AudioRxService.isRunning();
        btnToggle.setText(on ? "停止无线音响接收" : "开启无线音响接收");
        btnToggle.setBackgroundColor(on ? 0xFFDC2626 : 0xFF059669);
    }
}
