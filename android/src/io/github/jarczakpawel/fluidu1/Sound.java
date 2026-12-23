package io.github.jarczakpawel.fluidu1;

import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Process;
import android.os.SystemClock;

final class Sound {
    private static final int STOP = 0, START = 1, DATA = 2;

    private final Context context;
    private final Link link;
    private Player player;
    private Recorder recorder;

    Sound(Context context, Link link) {
        this.context = context;
        this.link = link;
    }

    static boolean allowed(Context context) {
        return context.checkCallingOrSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    synchronized void start() {
        Options options = new Options(context);
        boolean speaker = options.speaker(), microphone = options.microphone() && allowed(context);
        if (!speaker) {
            silence();
        }
        if (!microphone) {
            mute();
        }
        link.send(Protocol.message(Protocol.FROM_SOUND, (speaker ? 1 : 0) | (microphone ? 2 : 0), 0, 0));
    }

    synchronized void stop() {
        silence();
        mute();
    }

    private void silence() {
        if (player != null) {
            player.cancel();
            player = null;
        }
    }

    private void mute() {
        if (recorder != null) {
            recorder.running = false;
            recorder = null;
        }
    }

    synchronized void play(byte[] data, int at, int size, int action) {
        if (action == DATA) {
            if (player != null) {
                player.feed(data, at, size);
            }
        } else if (action == STOP) {
            if (player != null) {
                player.finish();
                player = null;
            }
        } else if (action == START && size >= 8) {
            if (player != null) {
                player.finish();
            }
            player = new Player(Protocol.get32(data, at), Protocol.get32(data, at + 4));
            player.start();
        }
    }

    synchronized void record(byte[] data, int at, int size, int action) {
        mute();
        if (action == START && size >= 4) {
            recorder = new Recorder(Protocol.get32(data, at));
            recorder.start();
        }
    }

    private final class Player extends Thread {
        private final int rate, channels, frame;
        private final byte[] ring;
        private int head, count;
        private boolean ended, cancelled;

        Player(int rate, int channels) {
            super("speaker");
            this.rate = rate;
            this.channels = channels;
            frame = channels * 2;
            ring = new byte[rate / 2 * frame];
        }

        synchronized void feed(byte[] data, int at, int size) {
            if (size > ring.length - count) {
                int drop = size - (ring.length - count);
                head = (head + drop) % ring.length;
                count -= drop;
            }
            int tail = (head + count) % ring.length, first = Math.min(size, ring.length - tail);
            System.arraycopy(data, at, ring, tail, first);
            System.arraycopy(data, at + first, ring, 0, size - first);
            count += size;
            notify();
        }

        synchronized void finish() {
            ended = true;
            notify();
        }

        synchronized void cancel() {
            cancelled = true;
            notify();
        }

        private synchronized int take(byte[] out, int most) {
            while (count == 0 && !ended && !cancelled) {
                try {
                    wait();
                } catch (InterruptedException e) {
                    cancelled = true;
                }
            }
            if (cancelled) {
                return 0;
            }
            int size = Math.min(most, count), first = Math.min(size, ring.length - head);
            System.arraycopy(ring, head, out, 0, first);
            System.arraycopy(ring, 0, out, first, size - first);
            head = (head + size) % ring.length;
            count -= size;
            return size;
        }

        private synchronized void gather(int bytes) {
            while (count < bytes && !ended && !cancelled) {
                try {
                    wait();
                } catch (InterruptedException e) {
                    cancelled = true;
                }
            }
        }

        private synchronized int waiting() {
            return count;
        }

        @Override
        public void run() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
            int layout = channels == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
            int least = AudioTrack.getMinBufferSize(rate, layout, AudioFormat.ENCODING_PCM_16BIT);
            if (least <= 0) {
                return;
            }
            int room = Math.max(least, rate / 10 * frame);
            AudioTrack track;
            try {
                track = new AudioTrack(AudioManager.STREAM_MUSIC, rate, layout, AudioFormat.ENCODING_PCM_16BIT, room,
                        AudioTrack.MODE_STREAM);
            } catch (IllegalArgumentException e) {
                return;
            }
            if (track.getState() != AudioTrack.STATE_INITIALIZED) {
                track.release();
                return;
            }
            int target = room + rate / 25 * frame, written = 0, size;
            byte[] block = new byte[rate / 50 * frame];
            gather(target);
            track.play();
            long report = SystemClock.elapsedRealtime() + 1000;
            while ((size = take(block, block.length)) > 0) {
                if (track.write(block, 0, size) < 0) {
                    break;
                }
                written += size / frame;
                long now = SystemClock.elapsedRealtime();
                if (now >= report) {
                    report = now + 250;
                    int queued = written - track.getPlaybackHeadPosition() + waiting() / frame;
                    byte[] level = Protocol.message(Protocol.FROM_LEVEL, 0, 0, 2);
                    Protocol.put16(level, 8, (queued - target / frame) * 1000 / rate);
                    link.send(level);
                }
            }
            track.stop();
            long limit = SystemClock.elapsedRealtime() + 1000;
            while (!cancelled && written - track.getPlaybackHeadPosition() > 0 && SystemClock.elapsedRealtime() < limit) {
                SystemClock.sleep(20);
            }
            track.release();
        }
    }

    private final class Recorder extends Thread {
        private final int wanted;
        volatile boolean running = true;

        Recorder(int rate) {
            super("microphone");
            wanted = rate;
        }

        private AudioRecord open(int rate) {
            int least = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (least <= 0) {
                return null;
            }
            try {
                AudioRecord record = new AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, Math.max(least * 2, rate / 5 * 2));
                if (record.getState() == AudioRecord.STATE_INITIALIZED) {
                    return record;
                }
                record.release();
            } catch (IllegalArgumentException e) {
                return null;
            }
            return null;
        }

        @Override
        public void run() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
            AudioRecord record = null;
            int rate = 0;
            for (int choice : new int[]{wanted, 48000, 44100, 22050, 16000, 11025, 8000}) {
                record = open(rate = choice);
                if (record != null) {
                    break;
                }
            }
            if (record == null) {
                return;
            }
            short[] in = new short[rate / 50];
            double step = (double) rate / wanted, at = 0;
            short last = 0;
            record.startRecording();
            while (running) {
                int size = record.read(in, 0, in.length);
                if (size <= 0) {
                    break;
                }
                int frames = rate == wanted ? size : (int) Math.max(0, Math.ceil((size - at) / step));
                byte[] b = Protocol.message(Protocol.FROM_MIC, 0, 0, frames * 2);
                for (int i = 0; i < frames; i++) {
                    int value;
                    if (rate == wanted) {
                        value = in[i];
                    } else {
                        int k = (int) at;
                        int from = k == 0 ? last : in[k - 1];
                        value = (int) (from + (in[k] - from) * (at - k));
                        at += step;
                    }
                    Protocol.put16(b, 8 + 2 * i, value);
                }
                at -= rate == wanted ? 0 : size;
                last = in[size - 1];
                if (frames > 0) {
                    link.send(b);
                }
            }
            record.release();
        }
    }
}
