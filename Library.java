package dev.soundboard;

import de.maxhenkel.voicechat.api.mp3.Mp3Decoder;
import net.fabricmc.loader.api.FabricLoader;
import org.lwjgl.stb.STBVorbis;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.libc.LibCStdlib;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** Speichern, Importieren, Herunterladen und Dekodieren der Sounds. */
public final class Library {
    static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("soundboard");
    private static final int MAX_BYTES = 10 * 1024 * 1024;
    private static final int MAX_SECONDS = 60;

    static void init() {
        try {
            Files.createDirectories(DIR);
        } catch (IOException e) {
            throw new RuntimeException("Soundboard-Ordner konnte nicht erstellt werden", e);
        }
    }

    static List<Path> list() {
        try (Stream<Path> files = Files.list(DIR)) {
            return new ArrayList<>(files.filter(p -> p.toString().toLowerCase().matches(".*\\.(mp3|wav|ogg)"))
                    .sorted().toList());
        } catch (IOException e) {
            return List.of();
        }
    }

    static void importFile(Path source) throws IOException {
        if (Files.size(source) > MAX_BYTES) throw new IOException("Datei ist größer als 10 MB");
        save(source.getFileName().toString(), Files.readAllBytes(source));
    }

    static void download(String url) throws IOException, InterruptedException {
        URI uri = URI.create(url.trim());
        if (!"https".equals(uri.getScheme()) && !"http".equals(uri.getScheme())) {
            throw new IOException("Link muss mit https:// beginnen");
        }
        HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(10)).build();
        HttpRequest request = HttpRequest.newBuilder(uri).header("User-Agent", "Soundboard-Mod")
                .timeout(Duration.ofSeconds(30)).build();
        HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = response.body()) {
            if (response.statusCode() != 200) throw new IOException("HTTP-Fehler " + response.statusCode());
            byte[] data = in.readNBytes(MAX_BYTES + 1);
            if (data.length > MAX_BYTES) throw new IOException("Datei ist größer als 10 MB");
            String path = uri.getPath() == null ? "" : uri.getPath();
            save(path.substring(path.lastIndexOf('/') + 1), data);
        }
    }

    private static void save(String name, byte[] data) throws IOException {
        String type = type(data);
        String base = name.replaceAll("(?i)\\.(mp3|wav|ogg)$", "").replaceAll("[^\\p{L}\\p{N} _-]", "_");
        if (base.isBlank()) base = "sound";
        if (base.length() > 40) base = base.substring(0, 40);
        Path target = DIR.resolve(base + "." + type);
        for (int i = 2; Files.exists(target); i++) target = DIR.resolve(base + "-" + i + "." + type);
        Files.write(target, data);
    }

    // Erkennt das Format am Inhalt, nicht an der Dateiendung.
    private static String type(byte[] d) throws IOException {
        if (d.length > 4) {
            String head = new String(d, 0, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
            if (head.equals("RIFF")) return "wav";
            if (head.equals("OggS")) return "ogg";
            if (head.startsWith("ID3") || ((d[0] & 0xFF) == 0xFF && (d[1] & 0xE0) == 0xE0)) return "mp3";
        }
        throw new IOException("Keine MP3-, WAV- oder OGG-Datei (Link muss direkt auf die Datei zeigen)");
    }

    /** Liefert 48 kHz, mono, 16 Bit. */
    static short[] decode(Path file) throws Exception {
        byte[] data = Files.readAllBytes(file);
        return switch (type(data)) {
            case "mp3" -> mp3(data);
            case "ogg" -> ogg(data);
            default -> wav(data);
        };
    }

    private static short[] mp3(byte[] data) throws IOException {
        if (VoicePlugin.api == null) throw new IOException("Simple Voice Chat ist noch nicht bereit");
        Mp3Decoder decoder = VoicePlugin.api.createMp3Decoder(new ByteArrayInputStream(data));
        if (decoder == null) throw new IOException("MP3 kann nicht gelesen werden");
        short[] samples = decoder.decode();
        AudioFormat format = decoder.getAudioFormat();
        return convert(samples, format.getChannels(), format.getSampleRate());
    }

    private static short[] wav(byte[] data) throws Exception {
        try (AudioInputStream in = AudioSystem.getAudioInputStream(new ByteArrayInputStream(data))) {
            AudioFormat source = in.getFormat();
            AudioFormat pcm = new AudioFormat(source.getSampleRate(), 16, source.getChannels(), true, false);
            try (AudioInputStream converted = AudioSystem.getAudioInputStream(pcm, in)) {
                byte[] bytes = converted.readAllBytes();
                short[] samples = new short[bytes.length / 2];
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);
                return convert(samples, pcm.getChannels(), pcm.getSampleRate());
            }
        }
    }

    private static short[] ogg(byte[] data) throws IOException {
        ByteBuffer input = MemoryUtil.memAlloc(data.length);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            input.put(data).flip();
            IntBuffer channels = stack.mallocInt(1);
            IntBuffer rate = stack.mallocInt(1);
            ShortBuffer output = STBVorbis.stb_vorbis_decode_memory(input, channels, rate);
            if (output == null) throw new IOException("OGG kann nicht gelesen werden (nur Vorbis)");
            try {
                short[] samples = new short[output.remaining()];
                output.get(samples);
                return convert(samples, channels.get(0), rate.get(0));
            } finally {
                LibCStdlib.free(output);
            }
        } finally {
            MemoryUtil.memFree(input);
        }
    }

    private static short[] convert(short[] in, int channels, float rate) throws IOException {
        if (channels < 1 || rate <= 0) throw new IOException("Unbekanntes Audioformat");
        int frames = in.length / channels;
        if (frames == 0) throw new IOException("Datei ist leer");
        if (frames / rate > MAX_SECONDS) throw new IOException("Sound ist länger als 60 Sekunden");
        short[] out = new short[(int) (frames * 48000L / rate)];
        for (int i = 0; i < out.length; i++) {
            double position = i * (double) rate / 48000;
            int a = Math.min((int) position, frames - 1);
            int b = Math.min(a + 1, frames - 1);
            double mixA = 0, mixB = 0;
            for (int c = 0; c < channels; c++) {
                mixA += in[a * channels + c];
                mixB += in[b * channels + c];
            }
            double t = position - a;
            out[i] = (short) ((mixA * (1 - t) + mixB * t) / channels);
        }
        return out;
    }
}
