package dev.soundboard;

import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.audiochannel.ClientStaticAudioChannel;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MergeClientSoundEvent;

import java.util.Arrays;
import java.util.UUID;

/** Mischt den gewählten Sound in das Mikrofonsignal. */
public class VoicePlugin implements VoicechatPlugin {
    private static final int FRAME = 960; // 20 ms bei 48 kHz mono
    static volatile VoicechatApi api;
    static volatile float volume = 0.5F;
    static volatile boolean hearSelf = true;
    private static volatile Playback current;
    private ClientStaticAudioChannel monitor;

    private static final class Playback {
        final short[] data;
        int position;
        Playback(short[] data) { this.data = data; }
    }

    static void play(short[] data) { current = new Playback(data); }

    static void stop() { current = null; }

    @Override
    public String getPluginId() { return "soundboard"; }

    @Override
    public void initialize(VoicechatApi voicechatApi) { api = voicechatApi; }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(MergeClientSoundEvent.class, this::onMerge);
    }

    // Wird vom Mikrofon-Thread alle 20 ms aufgerufen, auch ohne Push-to-Talk.
    private void onMerge(MergeClientSoundEvent event) {
        Playback playback = current;
        if (playback == null) return;

        short[] frame = Arrays.copyOfRange(playback.data, playback.position, playback.position + FRAME);
        for (int i = 0; i < frame.length; i++) frame[i] = (short) (frame[i] * volume);
        playback.position += FRAME;
        if (playback.position >= playback.data.length && current == playback) current = null;

        event.mergeAudio(frame);
        if (hearSelf) {
            if (monitor == null) monitor = event.getVoicechat().createStaticAudioChannel(UUID.randomUUID());
            monitor.play(frame);
        }
    }
}
