// SPDX-License-Identifier: MIT
package dev.dine.appcode.media.host;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

import junit.framework.Assert;

/* What a decoder gave: 16-bit PCM. */
public final class Heard {
	public final ByteArrayOutputStream pcm = new ByteArrayOutputStream();
	public final StringBuilder by_channels = new StringBuilder();
	public int rate, channels, times_off;
	private int frames;

	void add(byte[] bytes, int channels) {
		if (channels != this.channels)
			end();
		this.channels = channels;
		frames += bytes.length / 2 / channels;
		pcm.write(bytes, 0, bytes.length);
	}

	void end() {
		if (frames > 0)
			by_channels.append(by_channels.length() > 0 ? " " : "").append(channels).append(":").append(frames);
		frames = 0;
	}

	public int frames() {
		return pcm.size() / 2 / channels;
	}

	// frames in a row that no one hears, among n from the frame `from`
	int longestQuiet(int from, int n) {
		ShortBuffer pcm = ByteBuffer.wrap(this.pcm.toByteArray()).order(ByteOrder.nativeOrder()).asShortBuffer();
		int longest = 0, run = 0;
		for (int i = from; i < from + n; i++) {
			run = Math.abs(pcm.get(i * channels)) <= 32 ? run + 1 : 0;
			longest = Math.max(longest, run);
		}
		return longest;
	}

	public void check(String what, int frames, int rate, double... tones) {
		checkFrom(frames() / 10, what, frames, rate, tones);
	}

	/* Each channel's tone, by the upward zero crossings, from the frame `from` to nine tenths; a 440 Hz one has to be one
	 * sine without a jump. */
	public void checkFrom(int from, String what, int frames, int rate, double... tones) {
		Assert.assertEquals(what + ": frames", frames, frames());
		Assert.assertEquals(what + ": rate", rate, this.rate);
		Assert.assertEquals(what + ": channels", tones.length, channels);
		Assert.assertEquals(what + ": outputs at a wrong time", 0, times_off);
		ShortBuffer pcm = ByteBuffer.wrap(this.pcm.toByteArray()).order(ByteOrder.nativeOrder()).asShortBuffer();
		int n = frames * 9 / 10 - from;
		for (int channel = 0; channel < channels; channel++)
			Assert.assertEquals(what + ": channel " + channel + "'s tone", tones[channel], hz(pcm, channel, channels, from, n) * rate, 1.0);
		if (tones[0] != 440)
			return;
		double re = 0, im = 0, all = 0, step = 2 * Math.PI * 440 / rate;
		for (int i = 0; i < n; i++) {
			int x = pcm.get((from + i) * channels);
			re += x * Math.cos(step * i);
			im += x * Math.sin(step * i);
			all += (double)x * x;
		}
		Assert.assertTrue(what + ": silent", all / n > 1000 * 1000);
		double part = 200 * (re * re + im * im) / (n * all);
		Assert.assertTrue(what + ": only " + part + "% is one 440 Hz tone", part >= 97.5);
	}

	// periods per frame
	private static double hz(ShortBuffer pcm, int channel, int channels, int from, int n) {
		double first = 0, last = 0;
		int periods = -1, before = 0;
		for (int i = from; i < from + n; i++) {
			int x = pcm.get(i * channels + channel);
			if (before < 0 && x >= 0) {
				last = i - (double)x / (x - before);
				if (periods++ < 0)
					first = last;
			}
			before = x;
		}
		return periods > 0 ? periods / (last - first) : 0;
	}
}
