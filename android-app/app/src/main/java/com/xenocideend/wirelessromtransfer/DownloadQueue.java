package com.xenocideend.wirelessromtransfer;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** The list of games waiting to be downloaded or removed, in order. Safe to use from several threads. */
public final class DownloadQueue {
    public enum Action { DOWNLOAD, REMOVE }

    public enum State { QUEUED, RUNNING, DONE, FAILED }

    public static final class Item {
        public final String system;
        public final String key;
        public final String name;
        public final long size;
        public final Action action;
        public State state = State.QUEUED;
        public String message = "";

        public Item(String system, String key, String name, long size, Action action) {
            this.system = system;
            this.key = key;
            this.name = name;
            this.size = size;
            this.action = action;
        }

        public String id() {
            return GameItem.idOf(system, key);
        }

        public boolean finished() {
            return state == State.DONE || state == State.FAILED;
        }

        Item copy() {
            Item copy = new Item(system, key, name, size, action);
            copy.state = state;
            copy.message = message;
            return copy;
        }
    }

    private final List<Item> items = new ArrayList<>();
    private boolean paused;

    /** Adds the job unless the same one is already waiting or running. True when it was added. */
    public synchronized boolean add(Item item) {
        for (Item other : items) {
            if (!other.finished() && other.id().equals(item.id()) && other.action == item.action) {
                return false;
            }
        }
        items.removeIf(other -> other.finished() && other.id().equals(item.id()));
        items.add(item);
        return true;
    }

    /** Marks the first waiting job as running and returns it, or null when paused or nothing is waiting. */
    public synchronized Item next() {
        if (paused) {
            return null;
        }
        for (Item item : items) {
            if (item.state == State.QUEUED) {
                item.state = State.RUNNING;
                item.message = "";
                return item;
            }
        }
        return null;
    }

    public synchronized void finish(Item item, State state, String message) {
        item.state = state;
        item.message = message == null ? "" : message;
    }

    /** Takes a waiting or finished job off the list. A running one has to be stopped first. */
    public synchronized boolean remove(String id, Action action) {
        return items.removeIf(item -> item.id().equals(id) && item.action == action && item.state != State.RUNNING);
    }

    /** Moves a waiting job above the waiting job before it. */
    public synchronized boolean moveUp(String id, Action action) {
        int index = indexOf(id, action);
        if (index < 0 || items.get(index).state != State.QUEUED) {
            return false;
        }
        for (int before = index - 1; before >= 0; before--) {
            if (items.get(before).state == State.QUEUED) {
                items.add(before, items.remove(index));
                return true;
            }
        }
        return false;
    }

    private int indexOf(String id, Action action) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id().equals(id) && items.get(i).action == action) {
                return i;
            }
        }
        return -1;
    }

    public synchronized void clearFinished() {
        items.removeIf(Item::finished);
    }

    /** Drops every waiting job. A running one is left for the worker to stop. */
    public synchronized void dropWaiting() {
        items.removeIf(item -> item.state == State.QUEUED);
    }

    public synchronized void setPaused(boolean paused) {
        this.paused = paused;
    }

    public synchronized boolean paused() {
        return paused;
    }

    public synchronized int waiting() {
        int count = 0;
        for (Item item : items) {
            if (item.state == State.QUEUED) {
                count++;
            }
        }
        return count;
    }

    public synchronized long waitingBytes(Action action) {
        long total = 0;
        for (Item item : items) {
            if (!item.finished() && item.action == action) {
                total += item.size;
            }
        }
        return total;
    }

    public synchronized boolean isWaitingOrRunning(String id, Action action) {
        int index = indexOf(id, action);
        return index >= 0 && !items.get(index).finished();
    }

    public synchronized List<Item> items() {
        List<Item> copies = new ArrayList<>();
        for (Item item : items) {
            copies.add(item.copy());
        }
        return copies;
    }

    public synchronized JSONObject toJson() throws JSONException {
        JSONArray list = new JSONArray();
        for (Item item : items) {
            list.put(new JSONObject().put("system", item.system).put("key", item.key).put("name", item.name)
                .put("size", item.size).put("action", item.action.name()).put("state", item.state.name())
                .put("message", item.message));
        }
        return new JSONObject().put("paused", paused).put("items", list);
    }

    /** Loads a saved queue. A job that was running when the app stopped goes back to waiting. */
    public synchronized void load(JSONObject json) {
        items.clear();
        paused = json.optBoolean("paused");
        JSONArray list = json.optJSONArray("items");
        for (int i = 0; list != null && i < list.length(); i++) {
            JSONObject entry = list.optJSONObject(i);
            if (entry == null) {
                continue;
            }
            try {
                Item item = new Item(entry.getString("system"), entry.getString("key"), entry.optString("name"),
                    entry.optLong("size"), Action.valueOf(entry.optString("action", "DOWNLOAD")));
                State state = State.valueOf(entry.optString("state", "QUEUED"));
                item.state = state == State.RUNNING ? State.QUEUED : state;
                item.message = entry.optString("message");
                items.add(item);
            } catch (JSONException | IllegalArgumentException ignored) {
                // an entry from a newer or broken save is skipped
            }
        }
    }
}
