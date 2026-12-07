package com.niger.magcheckpro;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.ToneGenerator;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.webkit.JavascriptInterface;
import androidx.core.app.ActivityCompat;
import com.getcapacitor.BridgeActivity;
import java.util.Locale;

public class MainActivity extends BridgeActivity implements SensorEventListener {
    private SensorManager sensorManager;
    private Sensor magSensor;
    private boolean magRunning = false;
    private boolean audioRunning = false;
    private ToneGenerator toneGen;
    private TextToSpeech tts;
    private long lastBeep = 0;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getBridge() != null && getBridge().getWebView() != null) {
            getBridge().getWebView().addJavascriptInterface(new TechBridge(), "AndroidTech");
        }
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager != null) magSensor = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
        toneGen = new ToneGenerator(AudioManager.STREAM_MUSIC, 80);
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) tts.setLanguage(Locale.FRENCH);
        });
        ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.RECORD_AUDIO}, 404);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!magRunning || event.sensor.getType() != Sensor.TYPE_MAGNETIC_FIELD) return;
        double ut = Math.sqrt(event.values[0]*event.values[0] + event.values[1]*event.values[1] + event.values[2]*event.values[2]);
        long now = System.currentTimeMillis();
        if (ut > 65 && (now - lastBeep) > Math.max(150, 900 - (long)(ut * 2.5))) {
            lastBeep = now;
            if (toneGen != null) toneGen.startTone(ToneGenerator.TONE_PROP_BEEP, 60);
        }
        final String js = "if(window.onMagData) window.onMagData(" + ut + ");";
        runOnUiThread(() -> {
            if (getBridge() != null && getBridge().getWebView() != null) getBridge().getWebView().evaluateJavascript(js, null);
        });
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    private void startAudioListener() {
        if (audioRunning) return;
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return;
        audioRunning = true;
        new Thread(() -> {
            int bufSize = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            AudioRecord recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
            short[] buffer = new short[bufSize];
            recorder.startRecording();
            while (audioRunning) {
                int read = recorder.read(buffer, 0, bufSize);
                if (read > 0) {
                    double sum = 0;
                    int clicks = 0;
                    for (int i = 0; i < read; i++) {
                        sum += buffer[i] * buffer[i];
                        if (Math.abs(buffer[i]) > 14000) clicks++;
                    }
                    double rms = Math.sqrt(sum / read);
                    int db = (rms > 1) ? (int) (20 * Math.log10(rms)) : 0;
                    final int pics = clicks / 15;
                    final String js = "if(window.onAudioData) window.onAudioData(" + db + ", " + pics + ");";
                    runOnUiThread(() -> {
                        if (getBridge() != null && getBridge().getWebView() != null) getBridge().getWebView().evaluateJavascript(js, null);
                    });
                }
                try { Thread.sleep(300); } catch (Exception ignored) {}
            }
            recorder.stop();
            recorder.release();
        }).start();
    }

    public class TechBridge {
        @JavascriptInterface public void startMag() {
            magRunning = true;
            if (sensorManager != null && magSensor != null) { sensorManager.registerListener(MainActivity.this, magSensor, SensorManager.SENSOR_DELAY_UI); } else { runOnUiThread(() -> { if (getBridge() != null && getBridge().getWebView() != null) getBridge().getWebView().evaluateJavascript("if(window.onNoMagSensor) window.onNoMagSensor();", null); }); }
        }
        @JavascriptInterface public void stopMag() {
            magRunning = false;
            if (sensorManager != null) sensorManager.unregisterListener(MainActivity.this);
        }
        @JavascriptInterface public void startAudio() { startAudioListener(); }
        @JavascriptInterface public void stopAudio() { audioRunning = false; }
        @JavascriptInterface public void speak(String text) {
            if (tts != null) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "tech_tts");
        }
    }
}