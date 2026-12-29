package io.github.jarczakpawel.fluidu1;

import android.view.MotionEvent;

final class Touch {
    static final int UP = 0;
    static final int DOWN = 1;
    static final int MOVE = 2;
    static final int CANCEL = 3;
    private static final int NONE = -1;
    private static final int PANEL_MS = 600;

    private final Link link;
    private final int[] at = new int[4];
    private int first = NONE, second = NONE, resting = NONE;
    private boolean ended;

    Touch(Link link) {
        this.link = link;
    }

    boolean event(MotionEvent event, int width, int height) {
        int[] place = Picture.place(width, height);
        int index = event.getActionIndex(), finger = event.getPointerId(index);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                first = second = resting = NONE;
                ended = false;
                land(event, place, index, finger);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (event.getPointerCount() >= 3) {
                    cancel(event, place);
                    return event.getPointerCount() == 3 && event.getEventTime() - event.getDownTime() < PANEL_MS;
                }
                land(event, place, index, finger);
                break;
            case MotionEvent.ACTION_MOVE:
                if (first != NONE) {
                    send(event, place, MOVE);
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP:
                lift(event, place, finger);
                break;
            case MotionEvent.ACTION_CANCEL:
                cancel(event, place);
                break;
            default:
                break;
        }
        return false;
    }

    private void land(MotionEvent event, int[] place, int index, int finger) {
        float x = event.getX(index) - place[0], y = event.getY(index) - place[1];
        if (ended || second != NONE || x < 0 || y < 0 || x >= place[2] || y >= place[3]) {
            return;
        }
        if (first != NONE) {
            second = finger;
            send(event, place, MOVE);
            return;
        }
        first = resting == NONE ? finger : resting;
        second = resting == NONE ? NONE : finger;
        resting = NONE;
        send(event, place, DOWN);
    }

    private void lift(MotionEvent event, int[] place, int finger) {
        if (finger == resting) {
            resting = NONE;
        }
        if (first == NONE || finger != first && finger != second) {
            return;
        }
        int left = second == NONE ? NONE : finger == first ? second : first;
        send(event, place, second != NONE && event.getEventTime() - event.getDownTime() < PANEL_MS ? CANCEL : UP);
        first = second = NONE;
        resting = left;
    }

    private void cancel(MotionEvent event, int[] place) {
        if (first != NONE) {
            send(event, place, CANCEL);
        }
        first = second = resting = NONE;
        ended = true;
    }

    private void send(MotionEvent event, int[] place, int action) {
        put(event, place, first, 0);
        if (second != NONE) {
            put(event, place, second, 2);
        }
        link.touch(action, at, second == NONE ? 1 : 2);
    }

    private void put(MotionEvent event, int[] place, int finger, int to) {
        int index = event.findPointerIndex(finger);
        if (index < 0) {
            return;
        }
        at[to] = inside((event.getX(index) - place[0]) * Protocol.WIDTH / place[2], Protocol.WIDTH);
        at[to + 1] = inside((event.getY(index) - place[1]) * Protocol.HEIGHT / place[3], Protocol.HEIGHT);
    }

    private static int inside(float value, int size) {
        return Math.max(0, Math.min(size - 1, (int) value));
    }
}
