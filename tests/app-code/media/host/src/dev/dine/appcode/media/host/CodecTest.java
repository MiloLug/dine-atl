// SPDX-License-Identifier: MIT
package dev.dine.appcode.media.host;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaFormat;

import java.util.Arrays;

/* Every audio type the host decodes, against the frames and the tones of its packets. */
public class CodecTest extends android.test.InstrumentationTestCase {
	private static final String AAC = MediaFormat.MIMETYPE_AUDIO_AAC;
	private static final double[] TONE = {440, 440};

	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	// at first, after a flush at the end and after one in the middle, whose dropped packets aren't heard
	private void check(String mime, Decoding.Stream stream, int packetFrames, int frames, int rate, double... tones) throws Exception {
		boolean opus = mime.equals(MediaFormat.MIMETYPE_AUDIO_OPUS);
		MediaCodec codec = Decoding.decoder(mime, stream);
		try {
			Decoding.play(codec, stream, packetFrames, opus).check("whole", frames, rate, tones);
			codec.flush();
			Decoding.play(codec, stream, packetFrames, opus).check("flushed", frames, rate, tones);
			for (int i = 0; i < 3; i++)
				Decoding.queue(codec, stream.packets.get(i), i);
			codec.flush();
			Decoding.play(codec, stream, packetFrames, opus).check("cut", frames, rate, tones);
		} finally {
			codec.release();
		}
	}

	public void testAac() throws Exception {
		check(AAC, Decoding.read(context(), "packets_aac"), 1024, 45 * 1024, 44100, TONE);
	}

	public void testAacInAdts() throws Exception {
		check(AAC, Decoding.adts(Decoding.read(context(), "packets_aac"), 4, 2), 1024, 45 * 1024, 44100, TONE);
	}

	public void testHeAac() throws Exception {
		check(AAC, Decoding.read(context(), "packets_he_aac"), 2048, 25 * 2048, 44100, TONE);
	}

	public void testHeAacWhoseConfigNamesTheCoreOnly() throws Exception {
		Decoding.Stream stream = Decoding.read(context(), "packets_he_aac");
		stream.csd = new byte[] {0x13, (byte)0x90}; // AAC-LC, 22050 Hz, stereo
		check(AAC, stream, 2048, 25 * 2048, 44100, TONE);
	}

	public void testHeAacInAdts() throws Exception {
		check(AAC, Decoding.adts(Decoding.read(context(), "packets_he_aac"), 7, 2), 2048, 25 * 2048, 44100, TONE);
	}

	public void testMp3() throws Exception {
		check(MediaFormat.MIMETYPE_AUDIO_MPEG, Decoding.read(context(), "packets_mp3"), 1152, 40 * 1152, 44100, TONE);
	}

	public void testOpus() throws Exception {
		check(MediaFormat.MIMETYPE_AUDIO_OPUS, Decoding.read(context(), "packets_opus"), 960, 51 * 960 - 312, 48000, TONE);
	}

	// in AudioFormat's order: left, right, center, LFE, back pair
	public void testOpusOfSixChannels() throws Exception {
		check(MediaFormat.MIMETYPE_AUDIO_OPUS, Decoding.read(context(), "packets_opus_six"), 960, 26 * 960 - 312, 48000, 300, 400, 500, 60, 700, 800);
	}

	public void testFlac() throws Exception {
		check(MediaFormat.MIMETYPE_AUDIO_FLAC, Decoding.read(context(), "packets_flac"), 20000, 44100, 44100, TONE);
	}

	private static byte[] junk() {
		byte[] junk = new byte[200];
		Arrays.fill(junk, (byte)0xff);
		return junk;
	}

	private void checkSilence(Decoding.Stream stream, int packetFrames) throws Exception {
		stream.packets.set(stream.packets.size() / 2, junk());
		MediaCodec codec = Decoding.decoder(AAC, stream);
		try {
			Heard heard = Decoding.play(codec, stream, packetFrames, false);
			int packets = stream.packets.size();
			// with the broken packet's own frames or without: which one AOSP gives isn't known
			assertTrue(heard.frames() + " frames", heard.frames() == packets * packetFrames || heard.frames() == (packets - 1) * packetFrames);
			// the decoder may be late by less than a packet
			int quiet = heard.longestQuiet(stream.packets.size() / 2 * packetFrames, 2 * packetFrames);
			assertTrue(quiet + " quiet frames", quiet >= packetFrames / 2);
		} finally {
			codec.release();
		}
	}

	// AOSP's C2SoftAacDec puts silence in a broken packet's place; its other decoders, and it for a bad ADTS header, stop
	public void testABrokenAacPacketIsSilence() throws Exception {
		checkSilence(Decoding.read(context(), "packets_aac"), 1024);
	}

	public void testABrokenHeAacPacketIsSilence() throws Exception {
		checkSilence(Decoding.read(context(), "packets_he_aac"), 2048);
	}

	private void checkStops(String mime, Decoding.Stream stream, byte[] broken, int packetFrames) throws Exception {
		stream.packets.set(stream.packets.size() / 2, broken);
		MediaCodec codec = Decoding.decoder(mime, stream);
		try {
			int frames = Decoding.play(codec, stream, packetFrames, mime.equals(MediaFormat.MIMETYPE_AUDIO_OPUS)).frames();
			fail("decoded on, " + frames + " frames");
		} catch (IllegalStateException e) { // the codec is no longer executing; only a callback gets the CodecException
		} finally {
			codec.release();
		}
	}

	public void testAnAdtsHeaderOfMoreBytesThanThereAreStops() throws Exception {
		checkStops(AAC, Decoding.adts(Decoding.read(context(), "packets_aac"), 4, 2), new byte[] {-1, (byte)0xf1, 0x50, (byte)0x83, -1, (byte)0xe0, 0}, 1024);
	}

	public void testAnAdtsHeaderOfFewerBytesThanItsOwnStops() throws Exception {
		checkStops(AAC, Decoding.adts(Decoding.read(context(), "packets_aac"), 4, 2), new byte[] {-1, (byte)0xf1, 0x50, (byte)0x80, 0, 0, 0}, 1024);
	}

	public void testABrokenMp3PacketStops() throws Exception {
		checkStops(MediaFormat.MIMETYPE_AUDIO_MPEG, Decoding.read(context(), "packets_mp3"), junk(), 1152);
	}

	public void testABrokenOpusPacketStops() throws Exception {
		checkStops(MediaFormat.MIMETYPE_AUDIO_OPUS, Decoding.read(context(), "packets_opus"), junk(), 960);
	}

	public void testABrokenFlacPacketStops() throws Exception {
		checkStops(MediaFormat.MIMETYPE_AUDIO_FLAC, Decoding.read(context(), "packets_flac"), junk(), 20000);
	}

	// HE-AAC, whose decoder may hold frames back, then mono, then stereo in one ADTS stream
	public void testAChangeOfChannelsLosesNoFrames() throws Exception {
		Decoding.Stream stream = Decoding.adts(Decoding.read(context(), "packets_he_aac"), 7, 2);
		stream.packets.addAll(Decoding.adts(Decoding.read(context(), "packets_aac_mono"), 4, 1).packets);
		stream.packets.addAll(Decoding.adts(Decoding.read(context(), "packets_aac"), 4, 2).packets);
		stream.csd = new byte[0];
		MediaCodec codec = Decoding.decoder(AAC, stream);
		try {
			assertEquals("2:" + 25 * 2048 + " 1:" + 45 * 1024 + " 2:" + 45 * 1024, Decoding.play(codec, stream, 2048, false).by_channels.toString());
		} finally {
			codec.release();
		}
	}
}
