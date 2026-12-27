package dev.rsems.plexportsettingsmanager;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The open user.config, on the left side, and optionally a second one on the right side to
 * compare it with and to copy settings in either direction. Nothing is written before
 * {@link #save}.
 * <p>
 * Settings belong together if they have the same Id, or else the same name. So a setting that was
 * renamed on one side is still recognized. If the files have different formats, settings can only
 * be copied to the newer one.
 */
class ConfigComparison {

    enum Side {
        LEFT, RIGHT;

        Side other() { return this == LEFT ? RIGHT : LEFT; }
    }

    /**
     * Settings that belong together; one of them is null if it exists on one side only.
     *
     * @param differences {name, left value, right value}, empty if they are the same
     */
    record Row(OutputSetting left, OutputSetting right, List<String[]> differences) {

        OutputSetting get(Side side) { return side == Side.LEFT ? left : right; }

        boolean isComplete()  { return left != null && right != null; }

        boolean isIdentical() { return isComplete() && differences.isEmpty(); }
    }

    /** What {@link #copyAll} is going to do, as names of settings. */
    record Plan(List<String> overwritten, List<String> added, List<String> removed, boolean reordered) {

        boolean isEmpty() {
            return overwritten.isEmpty() && added.isEmpty() && removed.isEmpty() && !reordered;
        }
    }

    private static final class Config {
        final UserConfigService service = new UserConfigService();
        final boolean readOnly;
        List<OutputSetting> settings;
        boolean modified;

        Config(Path file, boolean readOnly) throws Exception {
            this.readOnly = readOnly;
            service.setConfigFile(file);
            load();
        }

        void load() throws Exception {
            settings = new ArrayList<>(service.load());
            modified = false;
        }
    }

    private final Map<Side, Config> configs = new EnumMap<>(Side.class);
    private List<Row> rows = List.of();

    ConfigComparison(Path file) throws Exception {
        this(file, false);
    }

    ConfigComparison(Path file, boolean readOnly) throws Exception {
        open(Side.LEFT, file, readOnly);
    }

    /** Opens a file on one side. If that fails, everything stays as it was. */
    void open(Side side, Path file) throws Exception {
        open(side, file, false);
    }

    /** @param readOnly don't allow to change the file, even if it would be possible */
    void open(Side side, Path file, boolean readOnly) throws Exception {
        configs.put(side, new Config(file, readOnly));
        compare();
    }

    void closeRight() {
        configs.remove(Side.RIGHT);
        compare();
    }

    /** Reads the files again and forgets all changes. */
    void reload() throws Exception {
        for (Config c : configs.values()) c.load();
        compare();
    }

    // ── State ─────────────────────────────────────────────────────────────────

    /** All settings in the order of the left side, those only on the right placed in between. */
    List<Row> rows() { return rows; }

    SettingsFormat format(Side side) { return configs.get(side).service.getFormat(); }

    boolean isComparing() { return configs.containsKey(Side.RIGHT); }

    Path file(Side side) { return configs.get(side).service.getConfigFile(); }

    boolean isWritable(Side side) {
        Config config = configs.get(side);
        return !config.readOnly && config.service.isWritable();
    }

    boolean isModified(Side side) { return configs.containsKey(side) && configs.get(side).modified; }

    boolean isModified() { return isModified(Side.LEFT) || isModified(Side.RIGHT); }

    boolean canCopyTo(Side target) {
        return isComparing() && isWritable(target) && !format(target).isBefore(format(target.other()));
    }

    /** True if the settings that exist on both sides are in a different order. */
    private boolean isOrderDifferent() {
        List<OutputSetting> right = configs.get(Side.RIGHT).settings;
        int last = -1;
        for (Row row : rowsOf(Side.LEFT)) {
            if (!row.isComplete()) continue;
            int index = right.indexOf(row.right);
            if (index < last) return true;
            last = index;
        }
        return false;
    }

    /** What gets lost when settings are converted to the newer format, with the settings' names. */
    Map<SettingsConverter.Note, List<String>> conversionNotes() {
        Map<SettingsConverter.Note, List<String>> notes = new EnumMap<>(SettingsConverter.Note.class);
        if (isComparing() && format(Side.LEFT) != format(Side.RIGHT)) {
            Side older = format(Side.LEFT).isBefore(format(Side.RIGHT)) ? Side.LEFT : Side.RIGHT;
            UserConfigService newer = configs.get(older.other()).service;
            for (OutputSetting s : configs.get(older).settings) newer.convert(s, notes);
        }
        return notes;
    }

    // ── Editing the open file ─────────────────────────────────────────────────

    /** Moves a setting of the left side by one position up (-1) or down (1). */
    void move(OutputSetting setting, int direction) {
        List<OutputSetting> settings = configs.get(Side.LEFT).settings;
        int index = settings.indexOf(setting);
        Collections.swap(settings, index, index + direction);
        leftChanged();
    }

    boolean canMove(OutputSetting setting, int direction) {
        List<OutputSetting> settings = configs.get(Side.LEFT).settings;
        int index = settings.indexOf(setting);
        return index >= 0 && index + direction >= 0 && index + direction < settings.size();
    }

    void rename(OutputSetting setting, String name) {
        setting.setOutputName(name);
        leftChanged();
    }

    void remove(OutputSetting setting) {
        configs.get(Side.LEFT).settings.remove(setting);
        leftChanged();
    }

    private void leftChanged() {
        configs.get(Side.LEFT).modified = true;
        compare();
    }

    /** Replaces the open file by one of its backups, after making a backup of it. */
    void restore(Path backup) throws Exception {
        Config left = configs.get(Side.LEFT);
        left.service.backup();
        left.service.restore(backup);
        left.load();
        compare();
    }

    // ── Copying ───────────────────────────────────────────────────────────────

    /** Copies one setting to {@code target}, replacing the one that belongs to it if there is one. */
    void copy(Row row, Side target) {
        requireCopyTo(target);
        OutputSetting source = row.get(target.other());
        if (source == null || row.isIdentical()) return;
        Config config = configs.get(target);
        if (row.get(target) != null) {
            config.service.overwriteSetting(row.get(target), config.service.convert(source, null));
        } else {
            config.settings.add(insertPosition(source, target), adopt(source, config, config.settings));
        }
        config.modified = true;
        compare();
    }

    /**
     * What {@link #copyAll} would do.
     *
     * @param mirror also remove the settings that only exist in {@code target}, and take over the order
     */
    Plan plan(Side target, boolean mirror) {
        Function<Row, String> sourceName = r -> r.get(target.other()).getOutputName();
        return new Plan(
                rows.stream().filter(r -> r.isComplete() && !r.isIdentical()).map(sourceName).toList(),
                rows.stream().filter(r -> r.get(target) == null).map(sourceName).toList(),
                !mirror ? List.of() : rows.stream().filter(r -> r.get(target.other()) == null)
                        .map(r -> r.get(target).getOutputName()).toList(),
                mirror && isOrderDifferent());
    }

    /** Copies all settings to {@code target}; see {@link #plan} for {@code mirror}. */
    void copyAll(Side target, boolean mirror) {
        requireCopyTo(target);
        if (mirror) {
            // first, so that their Ids are free again
            Config config = configs.get(target);
            for (Row row : rows) {
                if (row.get(target.other()) == null) {
                    config.settings.remove(row.get(target));
                    config.modified = true;
                }
            }
            compare();
        }
        for (Row row : rowsOf(target.other())) copy(row, target);
        if (mirror && isOrderDifferent()) {
            Config config = configs.get(target);
            config.settings = new ArrayList<>(rowsOf(target.other()).stream().map(r -> r.get(target)).toList());
            config.modified = true;
            compare();
        }
    }

    /** Writes the changed side, or both, each with a backup of its own. */
    void save() throws Exception {
        for (Config c : configs.values()) {
            if (!c.modified) continue;
            c.service.save(c.settings);
            c.settings.forEach(OutputSetting::resetModified);
            c.modified = false;
        }
    }

    private void requireCopyTo(Side target) {
        if (!canCopyTo(target)) throw new IllegalStateException("Cannot change the " + target + " side");
    }

    private static OutputSetting adopt(OutputSetting source, Config target, List<OutputSetting> existing) {
        return target.service.adoptSetting(target.service.convert(source, null), existing);
    }

    /** Behind the same setting as on the other side, as far as that one exists here. */
    private int insertPosition(OutputSetting source, Side target) {
        int position = 0;
        for (Row row : rowsOf(target.other())) {
            if (row.get(target.other()) == source) break;
            if (row.isComplete()) position = configs.get(target).settings.indexOf(row.get(target)) + 1;
        }
        return position;
    }

    // ── Comparison ────────────────────────────────────────────────────────────

    /** The rows with a setting on {@code side}, in the order of that side. */
    private List<Row> rowsOf(Side side) {
        Map<OutputSetting, Row> bySetting = new IdentityHashMap<>();
        for (Row row : rows) {
            if (row.get(side) != null) bySetting.put(row.get(side), row);
        }
        return configs.get(side).settings.stream().map(bySetting::get).toList();
    }

    private void compare() {
        List<OutputSetting> left = configs.get(Side.LEFT).settings;
        List<OutputSetting> right = isComparing() ? configs.get(Side.RIGHT).settings : List.of();
        Map<OutputSetting, OutputSetting> rightOf = new IdentityHashMap<>();
        match(left, right, rightOf, s -> s.getId() == null ? null : s.getId().toLowerCase());
        match(left, right, rightOf, OutputSetting::getOutputName);

        List<Row> result = new ArrayList<>();
        Map<OutputSetting, Row> rowOfRight = new IdentityHashMap<>();
        for (OutputSetting l : left) {
            OutputSetting r = rightOf.get(l);
            Row row = new Row(l, r, r == null ? List.of() : differences(l, r));
            result.add(row);
            if (r != null) rowOfRight.put(r, row);
        }
        Row previous = null;
        for (OutputSetting r : right) {
            Row row = rowOfRight.get(r);
            if (row == null) {
                row = new Row(null, r, List.of());
                result.add(indexOf(result, previous) + 1, row);
            }
            previous = row;
        }
        rows = List.copyOf(result);
    }

    /** Finds partners with the same key for the settings that have none yet. */
    private static void match(List<OutputSetting> left, List<OutputSetting> right,
                              Map<OutputSetting, OutputSetting> rightOf,
                              Function<OutputSetting, String> key) {
        Collection<OutputSetting> taken = rightOf.values();
        Map<String, OutputSetting> free = new HashMap<>();
        for (OutputSetting r : right) {
            if (key.apply(r) != null && taken.stream().noneMatch(t -> t == r)) {
                free.putIfAbsent(key.apply(r), r);
            }
        }
        for (OutputSetting l : left) {
            if (key.apply(l) == null || rightOf.containsKey(l)) continue;
            OutputSetting r = free.remove(key.apply(l));
            if (r != null) rightOf.put(l, r);
        }
    }

    /** Compares two settings in the newer one of their formats. */
    private List<String[]> differences(OutputSetting left, OutputSetting right) {
        if (format(Side.LEFT).isBefore(format(Side.RIGHT))) {
            left = configs.get(Side.RIGHT).service.convert(left, null);
        } else if (format(Side.RIGHT).isBefore(format(Side.LEFT))) {
            right = configs.get(Side.LEFT).service.convert(right, null);
        }
        return OutputSetting.differences(left, right);
    }

    private static int indexOf(List<Row> rows, Row row) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i) == row) return i;
        }
        return -1;
    }
}
