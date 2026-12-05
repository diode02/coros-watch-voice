package dev.watchvoice.audio;

import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.SystemClock;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Uses Android's Opus decoder; output rate is taken from the codec, normally 48 kHz. */
public final class WavDecoder {
    public static long decode(File source, File destination) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        boolean started = false, success = false;
        File temporary = new File(destination.getPath() + ".partial");
        try (RandomAccessFile wav = new RandomAccessFile(temporary, "rw")) {
            wav.setLength(0);
            wav.write(new byte[44]);
            extractor.setDataSource(source.getPath());
            int track = -1;
            for (int i = 0; i < extractor.getTrackCount(); i++)
                if ("audio/opus"
                        .equals(extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME))) {
                    track = i;
                    break;
                }
            if (track < 0) throw new IOException("No Opus track");
            extractor.selectTrack(track);
            MediaFormat format = extractor.getTrackFormat(track);
            codec = MediaCodec.createDecoderByType("audio/opus");
            codec.configure(format, null, null, 0);
            codec.start();
            started = true;
            boolean inputEnd = false, outputEnd = false;
            int rate = 48000, channels = 2;
            long bytes = 0, deadline = SystemClock.elapsedRealtime() + 30000;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (!outputEnd) {
                if (SystemClock.elapsedRealtime() > deadline)
                    throw new IOException("Decoder timed out");
                if (!inputEnd) {
                    int index = codec.dequeueInputBuffer(1000);
                    if (index >= 0) {
                        ByteBuffer input = codec.getInputBuffer(index);
                        input.clear();
                        int n = extractor.readSampleData(input, 0);
                        if (n < 0) {
                            codec.queueInputBuffer(
                                    index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputEnd = true;
                        } else {
                            codec.queueInputBuffer(
                                    index, 0, n, Math.max(0, extractor.getSampleTime()), 0);
                            extractor.advance();
                        }
                    }
                }
                int index = codec.dequeueOutputBuffer(info, 1000);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat output = codec.getOutputFormat();
                    rate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    channels = output.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if (output.containsKey(MediaFormat.KEY_PCM_ENCODING)
                            && output.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                    != AudioFormat.ENCODING_PCM_16BIT)
                        throw new IOException("Unsupported PCM encoding");
                } else if (index >= 0) {
                    if (info.size > 0) {
                        ByteBuffer data = codec.getOutputBuffer(index);
                        data.position(info.offset);
                        data.limit(info.offset + info.size);
                        byte[] chunk = new byte[info.size];
                        data.get(chunk);
                        wav.write(chunk);
                        bytes += chunk.length;
                    }
                    outputEnd = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    codec.releaseOutputBuffer(index, false);
                }
            }
            if (bytes == 0) throw new IOException("Empty decoded audio");
            ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
            header.put(new byte[] {'R', 'I', 'F', 'F'})
                    .putInt((int) bytes + 36)
                    .put(new byte[] {'W', 'A', 'V', 'E', 'f', 'm', 't', ' '})
                    .putInt(16)
                    .putShort((short) 1)
                    .putShort((short) channels)
                    .putInt(rate)
                    .putInt(rate * channels * 2)
                    .putShort((short) (channels * 2))
                    .putShort((short) 16)
                    .put(new byte[] {'d', 'a', 't', 'a'})
                    .putInt((int) bytes);
            wav.seek(0);
            wav.write(header.array());
            success = true;
            return bytes * 1000 / (rate * channels * 2);
        } finally {
            if (codec != null) {
                if (started) codec.stop();
                codec.release();
            }
            extractor.release();
            if (success) {
                if (!temporary.renameTo(destination))
                    throw new IOException("Could not finalize WAV");
            } else temporary.delete();
        }
    }
}
