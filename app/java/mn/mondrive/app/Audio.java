package mn.mondrive.app;

import android.content.Context;
import android.media.AudioManager;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.media.audiofx.Virtualizer;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Бүх апп-ийн гаралтын дуунд (session 0 = global mix) EQ болон эффект тавина.
 * Зарим толгой төхөөрөмж session 0-ийг дэмждэггүй — тэр үед ensure() false буцаана.
 */
class Audio {
    private Equalizer eq;
    private BassBoost bass;
    private Virtualizer virt;
    private LoudnessEnhancer loud;
    private boolean ready;

    private synchronized boolean ensure() {
        if (ready) return eq != null;
        ready = true;
        try {
            eq = new Equalizer(1000, 0);
        } catch (Throwable t) {
            eq = null;
            return false;
        }
        try { bass = new BassBoost(1000, 0); } catch (Throwable t) { bass = null; }
        try { virt = new Virtualizer(1000, 0); } catch (Throwable t) { virt = null; }
        try { loud = new LoudnessEnhancer(0); } catch (Throwable t) { loud = null; }
        return true;
    }

    JSONObject info(Context c) throws JSONException {
        JSONObject o = new JSONObject();
        if (!ensure()) { o.put("ok", false); return o; }
        o.put("ok", true);
        o.put("enabled", eq.getEnabled());
        short[] r = eq.getBandLevelRange();
        o.put("min", r[0]);
        o.put("max", r[1]);
        short n = eq.getNumberOfBands();
        JSONArray bands = new JSONArray();
        for (short i = 0; i < n; i++) {
            JSONObject b = new JSONObject();
            b.put("freq", eq.getCenterFreq(i) / 1000); // Hz
            b.put("level", eq.getBandLevel(i));
            bands.put(b);
        }
        o.put("bands", bands);
        JSONArray pre = new JSONArray();
        short np = eq.getNumberOfPresets();
        for (short i = 0; i < np; i++) pre.put(eq.getPresetName(i));
        o.put("presets", pre);
        o.put("bass", bass != null);
        o.put("virt", virt != null);
        o.put("loud", loud != null);
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        o.put("vol", am.getStreamVolume(AudioManager.STREAM_MUSIC));
        o.put("volMax", am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        return o;
    }

    void enable(boolean on) {
        if (ensure()) try { eq.setEnabled(on); } catch (Throwable ignored) {}
    }

    void setBand(int i, int level) {
        if (ensure()) try { eq.setBandLevel((short) i, (short) level); } catch (Throwable ignored) {}
    }

    void preset(int i) {
        if (ensure()) try { eq.usePreset((short) i); eq.setEnabled(true); } catch (Throwable ignored) {}
    }

    /** "Караоке" — дунд давтамжийг (хоолойн муж) таслаж хоолойг намдаана. Жинхэнэ салгалт биш. */
    void vocalCut(boolean on) {
        if (!ensure()) return;
        try {
            short[] r = eq.getBandLevelRange();
            short n = eq.getNumberOfBands();
            for (short i = 0; i < n; i++) {
                int f = eq.getCenterFreq(i) / 1000;
                eq.setBandLevel(i, (on && f >= 700 && f <= 5000) ? r[0] : (short) 0);
            }
            eq.setEnabled(true);
        } catch (Throwable ignored) {}
    }

    void bass(int s) {
        if (bass != null) try { bass.setEnabled(s > 0); if (s > 0) bass.setStrength((short) s); } catch (Throwable ignored) {}
    }

    void virtualizer(int s) {
        if (virt != null) try { virt.setEnabled(s > 0); if (s > 0) virt.setStrength((short) s); } catch (Throwable ignored) {}
    }

    void loudness(int mB) {
        if (loud != null) try { loud.setEnabled(mB > 0); if (mB > 0) loud.setTargetGain(mB); } catch (Throwable ignored) {}
    }
}
