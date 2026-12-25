// SPDX-License-Identifier: MIT
package dev.dine.media;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.media.PlaybackParams;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.media.SoundPool;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.view.Surface;
import android.view.SurfaceView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/* For the checks a person makes by ear or by hand (no row starts it): "Start tone" plays a 440 Hz
 * sine through a stream AudioTrack until "Stop tone", so the route can change or an interruption
 * come meanwhile; "Read volume" logs the music volume, to follow the volume buttons; the sound
 * buttons play the SoundPool section's wav and ogg once, the ogg looped until "Stop sounds", and a
 * burst of 20 short wav plays; the focus buttons request GAIN or MAY_DUCK and abandon it, the
 * listener logging what it hears; "Record 1 s" asks for RECORD_AUDIO and logs a second's frames
 * and their peak; the speech buttons speak through one TextToSpeech, a burst of two in turn, and
 * "Stop speech" cuts it off; the play buttons loop a file or play a stream through one MediaPlayer, "Play
 * with focus" the m4a under a GAIN request, "Play left" to the left side only, "Play fast" at speed 1.5,
 * "Play pair" the m4a and then the mp3 as its next player, and "Play ringtone" the ogg once as a Ringtone; "Show clip" shows
 * a moving test picture under itself for 5 s, decoded by MediaCodec, where video decoders exist (gtk).
 * Lines start "media: by-hand ". */
public class ByHandActivity extends Activity {
	private static final int RATE = 48000;
	// the tone's thread; a stop clears it, so a quick restart can't keep the old one playing
	private volatile Thread player;
	private SoundPool pool;
	private int wav, ogg, looping;
	private TextToSpeech speech;
	private MediaPlayer media;
	private MediaPlayer nextMedia; // of "Play pair", until it plays
	private Ringtone ringtone;
	private SurfaceView clip; // null before the first "Show clip": only gtk can make one

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		LinearLayout layout = new LinearLayout(this);
		layout.setOrientation(LinearLayout.VERTICAL);
		button(layout, "Show clip", () -> showClip(layout));
		Button start = new Button(this);
		start.setText("Start tone");
		start.setOnClickListener(v -> {
			if (player == null) {
				player = new Thread(this::tone);
				player.start();
			}
		});
		layout.addView(start);
		Button stop = new Button(this);
		stop.setText("Stop tone");
		stop.setOnClickListener(v -> player = null);
		layout.addView(stop);
		Button volume = new Button(this);
		volume.setText("Read volume");
		AudioManager audio = (AudioManager)getSystemService(AUDIO_SERVICE);
		volume.setOnClickListener(v -> MainActivity.log("by-hand volume " + audio.getStreamVolume(AudioManager.STREAM_MUSIC)));
		layout.addView(volume);
		pool = new SoundPool.Builder()
		           .setMaxStreams(8)
		           .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
		           .build();
		pool.setOnLoadCompleteListener((p, sampleId, status) -> MainActivity.log("by-hand sound loaded " + sampleId + " status " + status));
		wav = pool.load(this, R.raw.blip_wav, 1);
		ogg = pool.load(this, R.raw.blip_ogg, 1);
		button(layout, "Sound wav", () -> MainActivity.log("by-hand sound play " + pool.play(wav, 1, 1, 1, 0, 1)));
		button(layout, "Sound ogg", () -> MainActivity.log("by-hand sound play " + pool.play(ogg, 1, 1, 1, 0, 1)));
		button(layout, "Loop ogg", () -> {
			if (looping == 0)
				looping = pool.play(ogg, 1, 1, 1, -1, 1);
		});
		button(layout, "Stop sounds", () -> {
			pool.stop(looping);
			looping = 0;
		});
		Handler handler = new Handler();
		button(layout, "Burst of 20", () -> {
			for (int i = 0; i < 20; i++)
				handler.postDelayed(() -> pool.play(wav, 1, 1, 1, 0, 1), i * 50);
		});
		AudioManager.OnAudioFocusChangeListener listener = change -> MainActivity.log("by-hand focus heard " + change);
		button(layout, "Request focus", () -> MainActivity.log("by-hand focus request " + audio.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)));
		button(layout, "Request duck", () -> MainActivity.log("by-hand focus request " + audio.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)));
		button(layout, "Abandon focus", () -> MainActivity.log("by-hand focus abandon " + audio.abandonAudioFocus(listener)));
		button(layout, "Record 1 s", () -> requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 1));
		speech = new TextToSpeech(this, status -> MainActivity.log("by-hand speech init " + status));
		button(layout, "Speak", () -> speak(Locale.US, 1, 1, "This is the first sentence.", "And this is the second one."));
		button(layout, "Speak fast and high", () -> speak(Locale.US, 2, 1.5f, "This is twice as fast, and higher."));
		button(layout, "Speak German", () -> speak(Locale.GERMANY, 1, 1, "Guten Tag, das ist ein Satz auf Deutsch."));
		button(layout, "Speak long", () -> speak(Locale.US, 1, 1, "One, two, three, four, five, six, seven, eight, nine, ten, eleven, twelve, thirteen, fourteen, fifteen, sixteen, seventeen, eighteen, nineteen, twenty."));
		button(layout, "Stop speech", () -> MainActivity.log("by-hand speech stop " + speech.stop()));
		button(layout, "Play m4a", () -> play(resource(R.raw.tone_m4a), true));
		button(layout, "Play mp3", () -> play(resource(R.raw.tone_mp3), true));
		button(layout, "Play ogg", () -> play(resource(R.raw.blip_ogg), true));
		button(layout, "Play left", () -> {
			play(resource(R.raw.tone_m4a), true);
			media.setVolume(1, 0);
		});
		button(layout, "Play fast", () -> {
			play(resource(R.raw.tone_m4a), true);
			media.setOnPreparedListener(mp -> mp.setPlaybackParams(new PlaybackParams().setSpeed(1.5f)));
		});
		button(layout, "Play pair", () -> {
			stopPlaying();
			media = MediaPlayer.create(this, R.raw.tone_m4a);
			nextMedia = MediaPlayer.create(this, R.raw.tone_mp3);
			media.setNextMediaPlayer(nextMedia);
			media.setOnCompletionListener(mp -> {
				mp.release();
				media = nextMedia;
				nextMedia = null;
			});
			nextMedia.setOnCompletionListener(mp -> MainActivity.log("by-hand play pair completed"));
			media.start();
		});
		button(layout, "Play ringtone", () -> {
			stopPlaying();
			ringtone = RingtoneManager.getRingtone(this, resource(R.raw.blip_ogg));
			ringtone.play();
		});
		button(layout, "Play http", () -> play(Uri.parse("http://icecast.radiofrance.fr/fip-midfi.mp3"), false));
		button(layout, "Play HLS", () -> play(Uri.parse("https://devstreaming-cdn.apple.com/videos/streaming/examples/bipbop_4x3/bipbop_4x3_variant.m3u8"), false));
		button(layout, "Play with focus", () -> {
			MainActivity.log("by-hand focus request " + audio.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN));
			play(resource(R.raw.tone_m4a), true);
		});
		button(layout, "Pause or go on", () -> {
			if (media != null && media.isPlaying()) {
				media.pause();
				MainActivity.log("by-hand play paused at " + media.getCurrentPosition());
			} else if (media != null)
				media.start();
		});
		button(layout, "Stop playing", this::stopPlaying);
		ScrollView scroll = new ScrollView(this);
		scroll.addView(layout);
		setContentView(scroll);
	}

	private Uri resource(int id) {
		return Uri.parse("android.resource://" + getPackageName() + "/" + id);
	}

	private void play(Uri source, boolean loop) {
		stopPlaying();
		media = new MediaPlayer();
		media.setLooping(loop);
		media.setOnPreparedListener(mp -> {
			MainActivity.log("by-hand play prepared " + mp.getDuration());
			mp.start();
		});
		media.setOnBufferingUpdateListener((mp, percent) -> MainActivity.log("by-hand play buffered " + percent));
		media.setOnCompletionListener(mp -> MainActivity.log("by-hand play completed at " + mp.getCurrentPosition()));
		media.setOnErrorListener((mp, what, extra) -> {
			MainActivity.log("by-hand play error " + what + " " + extra);
			return true;
		});
		try {
			media.setDataSource(this, source);
			media.prepareAsync();
		} catch (IOException e) {
			MainActivity.log("by-hand play " + e);
		}
	}

	private void stopPlaying() {
		if (media != null)
			media.release();
		media = null;
		if (nextMedia != null)
			nextMedia.release();
		nextMedia = null;
		if (ringtone != null)
			ringtone.stop();
		ringtone = null;
	}

	private void showClip(LinearLayout layout) {
		MediaCodec codec;
		try {
			codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
		} catch (IOException e) {
			MainActivity.log("by-hand clip " + e);
			return;
		}
		if (clip == null) {
			clip = new SurfaceView(this);
			layout.addView(clip, 1, new LinearLayout.LayoutParams(320, 240));
		}
		Surface surface = clip.getHolder().getSurface();
		new Thread(() -> {
			try {
				MainActivity.log("by-hand clip frames " + decode(codec, surface));
			} catch (IOException | IllegalStateException e) {
				MainActivity.log("by-hand clip " + e);
			}
			codec.release();
		}).start();
	}

	private int decode(MediaCodec codec, Surface surface) throws IOException {
		List<byte[]> packets = clipPackets();
		codec.configure(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 160, 120), surface, null, 0);
		codec.start();
		MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
		long start = System.nanoTime() + 200 * 1000000L;
		int count = 5 * packets.size(), next = 0, frames = 0;
		for (;;) {
			int input = next < count ? codec.dequeueInputBuffer(0) : -1;
			if (input >= 0) {
				byte[] packet = packets.get(next++ % packets.size());
				codec.getInputBuffer(input).put(packet);
				codec.queueInputBuffer(input, 0, packet.length, 0, next == count ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
			}
			int output = codec.dequeueOutputBuffer(info, 10000);
			if (output < 0)
				continue;
			boolean frame = info.size > 0;
			if (frame) {
				long due = start + frames++ * 100 * 1000000L;
				SystemClock.sleep(Math.max(0, (due - System.nanoTime()) / 1000000 - 20));
				codec.releaseOutputBuffer(output, due);
			} else {
				codec.releaseOutputBuffer(output, false);
			}
			if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0)
				return frames;
		}
	}

	// a packet ends with its slice, the one there is per frame
	private List<byte[]> clipPackets() throws IOException {
		ByteArrayOutputStream all = new ByteArrayOutputStream();
		try (InputStream in = getResources().openRawResource(R.raw.clip)) {
			byte[] some = new byte[8192];
			for (int n; (n = in.read(some)) > 0;)
				all.write(some, 0, n);
		}
		byte[] bytes = all.toByteArray();
		List<byte[]> packets = new ArrayList<>();
		int from = 0;
		boolean slice = false;
		for (int i = 0; i + 3 < bytes.length; i++) {
			if (bytes[i] != 0 || bytes[i + 1] != 0 || bytes[i + 2] != 1)
				continue;
			if (slice) {
				packets.add(Arrays.copyOfRange(bytes, from, i));
				from = i;
			}
			int type = bytes[i + 3] & 0x1f;
			slice = type == 1 || type == 5;
		}
		packets.add(Arrays.copyOfRange(bytes, from, bytes.length));
		return packets;
	}

	@Override
	public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
		if (grantResults.length == 1 && grantResults[0] == PackageManager.PERMISSION_GRANTED)
			new Thread(this::record).start();
		else
			MainActivity.log("by-hand record denied");
	}

	private void speak(Locale language, float rate, float pitch, String... texts) {
		MainActivity.log("by-hand speech language " + speech.setLanguage(language));
		speech.setSpeechRate(rate);
		speech.setPitch(pitch);
		for (String text : texts)
			speech.speak(text, TextToSpeech.QUEUE_ADD, null, null);
	}

	private void record() {
		AudioRecord record = new AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
		                                     AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT) * 4);
		if (record.getState() != AudioRecord.STATE_INITIALIZED) {
			MainActivity.log("by-hand record state " + record.getState());
			record.release();
			return;
		}
		short[] second = new short[RATE];
		record.startRecording();
		int read = 0;
		while (read < second.length) {
			int n = record.read(second, read, second.length - read);
			if (n <= 0)
				break;
			read += n;
		}
		record.stop();
		record.release();
		int peak = 0;
		for (int i = 0; i < read; i++)
			peak = Math.max(peak, Math.abs(second[i]));
		MainActivity.log("by-hand record read " + read + " peak " + peak);
	}

	private void button(LinearLayout layout, String text, Runnable action) {
		Button button = new Button(this);
		button.setText(text);
		button.setOnClickListener(v -> action.run());
		layout.addView(button);
	}

	@Override
	protected void onDestroy() {
		player = null;
		pool.release();
		speech.shutdown();
		stopPlaying();
		super.onDestroy();
	}

	private void tone() {
		short[] samples = new short[RATE / 10];
		AudioTrack track = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
		                                  AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT),
		                                  AudioTrack.MODE_STREAM);
		track.play();
		long wrote = 0;
		boolean last = false;
		for (long at = 0; !last; at += samples.length) {
			last = player != Thread.currentThread();
			for (int i = 0; i < samples.length; i++) {
				double fade = last ? 1 - (double)i / samples.length : 1;
				samples[i] = (short)(8000 * fade * Math.sin(2 * Math.PI * 440 * (at + i) / RATE));
			}
			int n = track.write(samples, 0, samples.length);
			if (n < 0)
				break;
			wrote += n;
		}
		MainActivity.log("by-hand tone wrote " + wrote);
		track.stop();
		// a release cuts what still waits to play, the fade
		SystemClock.sleep(500);
		track.release();
	}
}
