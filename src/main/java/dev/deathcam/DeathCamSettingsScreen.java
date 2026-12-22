package dev.deathcam;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/** F10 settings menu for DeathCam. */
public final class DeathCamSettingsScreen extends Screen {
    private SpeedSlider speedSlider;
    private EditBox speedBox;
    private boolean updatingBox;
    private String lastValidText = "";

    private Button menuKeyButton;
    private Button lostKeyButton;
    private Button returnKeyButton;
    private Button copyKeyButton;
    private Button orbitKeyButton;
    private KeyMapping listening; // the key binding currently waiting for a key press, or null

    private static int tab; // which page of the menu is open (kept while the menu is rebuilt)

    private final net.minecraft.client.gui.screens.Screen parent; // where Done returns to (Mod Menu's list), or null to close

    public DeathCamSettingsScreen() { this(null); }

    public DeathCamSettingsScreen(net.minecraft.client.gui.screens.Screen parent) {
        super(Component.literal("Beyond Death Settings"));
        this.parent = parent;
    }

    private final java.util.List<net.minecraft.client.gui.components.AbstractWidget> all = new java.util.ArrayList<>();

    private <T extends net.minecraft.client.gui.components.AbstractWidget> T track(T widget) {
        all.add(widget);
        return this.addRenderableWidget(widget);
    }

    /**
     * Makes the menu fit any window: centred when it fits, split into two columns when it is too tall and the window
     * is wide enough, and as a last resort squeezed together (rows may touch, but nothing leaves the screen).
     */
    private void fitToScreen() {
        if (all.isEmpty()) return;
        int top = Integer.MAX_VALUE, bottom = Integer.MIN_VALUE;
        for (var w : all) { top = Math.min(top, w.getY()); bottom = Math.max(bottom, w.getY() + w.getHeight()); }
        final int margin = 34; // room for the tab row on top and Done at the bottom
        int avail = this.height - margin * 2;
        int total = bottom - top;
        if (total <= avail) { // fits: centre it vertically
            int shift = Math.max(margin, (this.height - total) / 2) - top;
            for (var w : all) w.setY(w.getY() + shift);
            return;
        }
        if (this.width >= 440) { // two columns, split at a row boundary near the middle
            java.util.TreeSet<Integer> rows = new java.util.TreeSet<>();
            for (var w : all) rows.add(w.getY());
            int split = top, best = Integer.MAX_VALUE;
            for (int pass = 0; pass < 2 && best == Integer.MAX_VALUE; pass++) { // pass 1 ignores the group when it would leave no place to split
                for (int r : rows) {
                    if (r == top) continue;
                    if (pass == 0 && groupTop >= 0 && r > groupTop && r <= groupBottom) continue; // keep Spectate and Extras together in one column
                    int worst = Math.max(r - top, bottom - r);
                    if (worst < best) { best = worst; split = r; }
                }
            }
            int colHeight = best;
            int shiftY = Math.max(margin, (this.height - colHeight) / 2) - top;
            for (var w : all) {
                boolean second = w.getY() >= split;
                int y = second ? w.getY() - (split - top) : w.getY();
                w.setY(y + shiftY);
                w.setX(w.getX() + (second ? 112 : -112));
            }
            if (colHeight <= avail) return;
            total = colHeight;
            top = top + shiftY;
        } // else: a narrow window and still too tall: squeeze the rows together below
        double scale = Math.min(1.0, (double) avail / total);
        int base = top;
        for (var w : all) w.setY(margin + (int) Math.round((w.getY() - base) * scale));
    }

    @Override
    protected void init() {
        all.clear();
        listening = null;
        int center = this.width / 2;
        int y = Math.max(6, this.height / 2 - 148);
        final int step = 22;

        // the pages: one row of tabs on top, Done fixed at the bottom
        String[] tabs = { "Camera", "Death screen", "Players", "Keybinds" };
        for (int i = 0; i < tabs.length; i++) {
            final int t = i;
            Button tb = Button.builder(Component.literal(tabs[i]), b -> {
                tab = t;
                Minecraft.getInstance().gui.setScreen(new DeathCamSettingsScreen(parent));
            }).bounds(center - 160 + i * 81, 8, 78, 20).build();
            tb.active = tab != i; // the open page is greyed out
            this.addRenderableWidget(tb);
        }

        if (tab == 0) {
        // Speed: slider (0-5) plus a type box; both stay in sync and are clamped to 0-5.
        speedSlider = new SpeedSlider(center - 105, y, 140, 20);
        track(speedSlider);

        speedBox = new EditBox(this.font, center + 41, y, 64, 20, Component.literal("Speed"));
        speedBox.setMaxLength(4);
        lastValidText = fmt(DeathCamConfig.speed);
        speedBox.setValue(lastValidText);
        speedBox.setResponder(this::onSpeedTyped);
        track(speedBox);
        y += step;

        // Walk as a ghost (Reanimate): walk on the ground instead of flying, to look closely at where you died. Closes the menu.
        track(Button.builder(
                Component.literal(DeathCam.isGhost() ? "Stop walking (back to freecam)" : "Walk as a ghost"),
                button -> {
                    DeathCam.setGhostMode(Minecraft.getInstance(), !DeathCam.isGhost());
                    onClose();
                }).bounds(center - 105, y, 210, 20).build());
        y += step;
        if (DeathCamConfig.extras) { // Second Chance sits under Walk as a ghost (an Extras feature)
        // Second Chance: the extra life on its own (ten hearts, your gear back, you can be hurt by almost anything), with no copy to fight.
        Button secondChance = Button.builder(secondChanceLabel(), button -> {
            Minecraft mc = Minecraft.getInstance();
            if (DeathCam.isSuperLife()) {
                DeathCam.setSuperLife(false);
                button.setMessage(secondChanceLabel());
                return;
            }
            KillerDuel.setNoCopies(true);
            if (!DeathCam.isGhost()) DeathCam.setGhostMode(mc, true);
            DeathCam.setSuperLife(true);
            onClose();
        }).bounds(center - 105, y, 210, 20).build();
        secondChance.active = DeathCam.isSuperLife() || DeathCam.canSpectate() || DeathCam.isGhost();
        track(secondChance);
        y += step;
        }

        Button orbitButton = Button.builder(Component.literal(Orbit.active() ? "Orbit: ON (stop)" : "Orbit around your body"), button -> {
            Orbit.toggle(Minecraft.getInstance());
            onClose();
        }).bounds(center - 105, y, 210, 20).build();
        orbitButton.active = Orbit.active() || Orbit.can();
        track(orbitButton);
        y += step + 6; // a little air between movement and display options

        track(Button.builder(toggleLabel("Smooth movement", DeathCamConfig.smoothMovement), button -> {
            DeathCamConfig.smoothMovement = !DeathCamConfig.smoothMovement;
            DeathCamConfig.save();
            button.setMessage(toggleLabel("Smooth movement", DeathCamConfig.smoothMovement));
        }).bounds(center - 105, y, 210, 20).build());
        y += step;

        track(Button.builder(toggleLabel("HUD", DeathCamConfig.showHud), button -> {
            DeathCamConfig.showHud = !DeathCamConfig.showHud;
            DeathCamConfig.save();
            button.setMessage(toggleLabel("HUD", DeathCamConfig.showHud));
        }).bounds(center - 105, y, 103, 20).build());
        track(Button.builder(toggleLabel("Hand", DeathCamConfig.showHand), button -> {
            DeathCamConfig.showHand = !DeathCamConfig.showHand;
            DeathCamConfig.save();
            button.setMessage(toggleLabel("Hand", DeathCamConfig.showHand));
        }).bounds(center + 2, y, 103, 20).build());
        y += step;

        }
        if (tab == 1) {
        track(Button.builder(toggleLabel("Death marker", DeathCamConfig.deathMarker), button -> {
            DeathCamConfig.deathMarker = !DeathCamConfig.deathMarker;
            DeathCamConfig.save();
            button.setMessage(toggleLabel("Death marker", DeathCamConfig.deathMarker));
        }).bounds(center - 105, y, 210, 20).build());
        y += step;

        track(Button.builder(toggleLabel("Items timer", DeathCamConfig.itemTimer), button -> {
            DeathCamConfig.itemTimer = !DeathCamConfig.itemTimer;
            DeathCamConfig.save();
            button.setMessage(toggleLabel("Items timer", DeathCamConfig.itemTimer));
        }).bounds(center - 105, y, 210, 20).build());
        y += step;

        track(Button.builder(Component.literal("View lost items"), button ->
                Minecraft.getInstance().gui.setScreen(new LostItemsScreen(this))
        ).bounds(center - 105, y, 210, 20).build());
        y += step;

        // which extra buttons the death screen shows (Freecam is always there)
        track(Button.builder(toggleLabel("Death screen: Lost items button", DeathCamConfig.deathLostItems), button -> {
            DeathCamConfig.deathLostItems = !DeathCamConfig.deathLostItems;
            DeathCamConfig.save();
            button.setMessage(toggleLabel("Death screen: Lost items button", DeathCamConfig.deathLostItems));
        }).bounds(center - 105, y, 210, 20).build());
        y += step;
        track(Button.builder(toggleLabel("Death screen: Copy coords button", DeathCamConfig.deathCopyCoords), button -> {
            DeathCamConfig.deathCopyCoords = !DeathCamConfig.deathCopyCoords;
            DeathCamConfig.save();
            button.setMessage(toggleLabel("Death screen: Copy coords button", DeathCamConfig.deathCopyCoords));
        }).bounds(center - 105, y, 210, 20).build());
        y += step;

        }
        if (tab == 2) {
        // All the player buttons sit together at the bottom: Spectate, its player picker, then Extras (which holds the Rematch and Practice buttons).
        groupTop = y;
        boolean canSpec = DeathCam.canSpectate();
        Button specButton = Button.builder(spectateLabel(canSpec), button -> {
            Minecraft mc = Minecraft.getInstance();
            if (DeathCam.spectated() != null) {
                DeathCam.stopSpectating(mc);
                button.setMessage(spectateLabel(true));
            } else if (DeathCam.spectateByName(mc, lastSpectate)) {
                onClose();
            } else {
                button.setMessage(Component.literal("Player not found nearby"));
            }
        }).bounds(center - 105, y, 210, 20).build();
        specButton.active = canSpec;
        track(specButton);
        y += step;
        // Name box: type a name (the start of it is enough) and press Spectate; the List button picks from everyone loaded nearby.
        nameBox = new EditBox(this.font, center - 105, y, 150, 20, Component.literal("Player name"));
        nameBox.setMaxLength(16);
        var shown = DeathCam.spectated();
        nameBox.setValue(shown != null ? shown.getName().getString() : lastSpectate);
        nameBox.setResponder(text -> lastSpectate = text.trim());
        nameBox.active = canSpec;
        track(nameBox);
        spectateBox = Button.builder(Component.literal("List \u25BC"), button -> Minecraft.getInstance().gui.setScreen(new SpectatePickScreen(this, name -> lastSpectate = name)))
                .bounds(center + 49, y, 56, 20).build();
        spectateBox.active = canSpec;
        track(spectateBox);
        y += step + 6; // spectating and the rematch group are separate

        if (DeathCamConfig.extras) {
        // Rematch: fight a copy of whatever killed you (client-side only). Turns on the ghost body and the extra life for you.
        Button superButton = Button.builder(superLabel(), button -> {
            Minecraft mc = Minecraft.getInstance();
            if (DeathCam.isSuperLife()) {
                DeathCam.setSuperLife(false);
                button.setMessage(superLabel());
                return;
            }
            if (!KillerDuel.hasFoes()) return;
            KillerDuel.setNoCopies(false);
            if (!DeathCam.isGhost()) DeathCam.setGhostMode(mc, true);
            DeathCam.setSuperLife(true);
            onClose(); // the fight starts after a 3 second countdown
        }).bounds(center - 105, y, 210, 20).build();
        superButton.active = DeathCam.isSuperLife() || (DeathCamConfig.fightKiller && KillerDuel.hasFoes());
        track(superButton);
        y += step;

        track(Button.builder(killerLabel(), button -> {
            // Off -> Low -> Medium -> High -> Extreme -> Off
            if (!DeathCamConfig.fightKiller) { DeathCamConfig.fightKiller = true; DeathCamConfig.rematchLevel = 0; }
            else if (DeathCamConfig.rematchLevel >= 3) DeathCamConfig.fightKiller = false;
            else DeathCamConfig.rematchLevel++;
            DeathCamConfig.save();
            button.setMessage(killerLabel());
        }).bounds(center - 105, y, 210, 20).build());
        y += step;

        // Kits: one button; inside, a switch picks whether you are choosing the killer's kit or your own
        track(Button.builder(kitLabel(), button -> {
            Minecraft.getInstance().gui.setScreen(new KitScreen(this, false)); // the list of kits (right click one to see its items)
        }).bounds(center - 105, y, 210, 20).build());
        y += step + 6;

        // Practice: fight a copy of any player you saw recently
        Button practiceButton = Button.builder(Component.literal("Practice: fight a player"),
                button -> Minecraft.getInstance().gui.setScreen(new PracticePickScreen(this))).bounds(center - 105, y, 210, 20).build();
        practiceButton.active = DeathCam.canSpectate() || DeathCam.isGhost();
        track(practiceButton);
        y += step;

        // Record play styles: other players' habits are remembered (counts only, in a local file) and make their Rematch copy fight like them
        track(Button.builder(toggleLabel("Record play styles", DeathCamConfig.recordStyles), button -> {
            DeathCamConfig.recordStyles = !DeathCamConfig.recordStyles;
            DeathCamConfig.save();
            button.setMessage(toggleLabel("Record play styles", DeathCamConfig.recordStyles));
        }).bounds(center - 105, y, 210, 20).build());
        y += step;
        if (DeathCamConfig.recordStyles && KillerDuel.styleCount() > 0) {
            track(Button.builder(Component.literal("Forget recorded styles (" + KillerDuel.styleCount() + ")"), button -> {
                KillerDuel.clearStyles();
                Minecraft.getInstance().gui.setScreen(new DeathCamSettingsScreen(parent));
            }).bounds(center - 105, y, 210, 20).build());
            y += step;
        }

        }
        groupBottom = y - step;
        y += 6;

        }
        if (tab == 3) {
        // Keybinds: click a button, then press the new key (Esc cancels).
        menuKeyButton = Button.builder(Component.empty(), button -> startListening(DeathCam.menuKey()))
                .bounds(center - 105, y, 103, 20).build();
        lostKeyButton = Button.builder(Component.empty(), button -> startListening(DeathCam.lostItemsKey()))
                .bounds(center + 2, y, 103, 20).build();
        track(menuKeyButton);
        track(lostKeyButton);
        returnKeyButton = Button.builder(Component.empty(), button -> startListening(DeathCam.returnKey()))
                .bounds(center - 105, y + step, 210, 20).build();
        track(returnKeyButton);
        copyKeyButton = Button.builder(Component.empty(), button -> startListening(DeathCam.copyCoordsKey()))
                .bounds(center - 105, y + step * 2, 210, 20).build();
        track(copyKeyButton);
        orbitKeyButton = Button.builder(Component.empty(), button -> startListening(Orbit.key()))
                .bounds(center - 105, y + step * 3, 210, 20).build();
        track(orbitKeyButton);
        refreshKeyButtons();
        y += step * 4;

        track(Button.builder(Component.literal("Reset keybinds"), button -> {
            resetKey(DeathCam.menuKey());
            resetKey(DeathCam.lostItemsKey());
            resetKey(DeathCam.returnKey());
            resetKey(DeathCam.copyCoordsKey());
            resetKey(DeathCam.deathMapKey());
            resetKey(Orbit.key());
            KeyMapping.resetMapping();
            Minecraft.getInstance().options.save();
            listening = null;
            refreshKeyButtons();
        }).bounds(center - 105, y, 210, 20).build());
        y += step + 6;

        }
        y += step + 6;

        this.addRenderableWidget(Button.builder(Component.literal("Done"), button -> onClose())
                .bounds(center - 105, this.height - 28, 210, 20).build());
        fitToScreen();
    }

    // ---- keybinds ---------------------------------------------------------------------------------

    private void startListening(KeyMapping key) {
        listening = key;
        refreshKeyButtons();
    }

    private static void resetKey(KeyMapping key) {
        if (key != null) key.setKey(key.getDefaultKey());
    }

    private void refreshKeyButtons() {
        if (menuKeyButton != null) menuKeyButton.setMessage(keyLabel("Menu", DeathCam.menuKey()));
        if (lostKeyButton != null) lostKeyButton.setMessage(keyLabel("Lost items", DeathCam.lostItemsKey()));
        if (returnKeyButton != null) returnKeyButton.setMessage(returnLabel());
        if (copyKeyButton != null) copyKeyButton.setMessage(keyLabel("Copy death coordinates", DeathCam.copyCoordsKey()));
        if (orbitKeyButton != null) orbitKeyButton.setMessage(keyLabel("Orbit", Orbit.key()));
    }

    /** Unbound means "use the inventory key", so show which key that currently is. */
    private Component returnLabel() {
        KeyMapping key = DeathCam.returnKey();
        if (key == listening) return Component.literal("Return to death screen: > press a key <");
        if (key.isUnbound()) {
            return Component.literal("Return to death screen: ")
                    .append(Minecraft.getInstance().options.keyInventory.getTranslatedKeyMessage())
                    .append(Component.literal(" (inventory key)"));
        }
        return Component.literal("Return to death screen: ").append(key.getTranslatedKeyMessage());
    }

    private Component keyLabel(String name, KeyMapping key) {
        if (key == listening) return Component.literal(name + ": > press a key <");
        return Component.literal(name + ": ").append(key.getTranslatedKeyMessage());
    }

    // ---- speed ------------------------------------------------------------------------------------

    private static String fmt(double v) {
        return java.math.BigDecimal.valueOf(Math.round(v * 100.0) / 100.0).stripTrailingZeros().toPlainString();
    }

    /** Updates the in-memory speed only; it is written to disk once, when this screen closes. */
    private void setSpeed(double v) {
        DeathCamConfig.speed = Math.round(DeathCamConfig.clamp(v, DeathCamConfig.MIN_SPEED, DeathCamConfig.MAX_SPEED) * 100.0) / 100.0;
    }

    /** Called for every edit of the type box. Out-of-range numbers snap to 0 or 5. */
    private void onSpeedTyped(String text) {
        if (updatingBox) return;

        // EditBox#setFilter doesn't exist in 26.2, so validate here: reject anything that isn't a plain number.
        if (!text.matches("\\d{0,2}(\\.\\d{0,2})?")) {
            updatingBox = true;
            speedBox.setValue(lastValidText);
            updatingBox = false;
            return;
        }
        lastValidText = text;

        double parsed;
        try { parsed = Double.parseDouble(text); }
        catch (NumberFormatException e) { return; } // empty or "." while typing: wait for a real number

        double clamped = DeathCamConfig.clamp(parsed, DeathCamConfig.MIN_SPEED, DeathCamConfig.MAX_SPEED);
        setSpeed(clamped);
        if (clamped != parsed) {
            updatingBox = true;
            lastValidText = fmt(clamped);
            speedBox.setValue(lastValidText);
            updatingBox = false;
        }
        speedSlider.syncFromConfig();
    }

    private final class SpeedSlider extends AbstractSliderButton {
        SpeedSlider(int x, int y, int w, int h) {
            super(x, y, w, h, Component.empty(), DeathCamConfig.speed / DeathCamConfig.MAX_SPEED);
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            this.setMessage(Component.literal("Freecam speed: " + fmt(this.value * DeathCamConfig.MAX_SPEED)));
        }

        @Override
        protected void applyValue() {
            setSpeed(this.value * DeathCamConfig.MAX_SPEED);
            if (speedBox != null) {
                updatingBox = true;
                lastValidText = fmt(DeathCamConfig.speed);
                speedBox.setValue(lastValidText);
                updatingBox = false;
            }
        }

        void syncFromConfig() {
            this.value = DeathCamConfig.speed / DeathCamConfig.MAX_SPEED;
            updateMessage();
        }
    }

    private static Component secondChanceLabel() {
        return Component.literal("Second Chance");
    }

    private static Component superLabel() {
        if (DeathCam.isSuperLife() && KillerDuel.noCopies()) return Component.literal("Rematch (Second Chance is on)");
        if (DeathCam.isSuperLife()) return Component.literal("Rematch: ON (click to end)");
        if (!DeathCamConfig.fightKiller) return Component.literal("Rematch (switched off above)");
        if (!KillerDuel.hasFoes()) return Component.literal("Rematch (no killer to fight)");
        return Component.literal("Rematch: fight your killer");
    }

    private Button spectateBox;
    private EditBox nameBox;
    private int groupTop = -1, groupBottom = -1; // the Spectate .. Extras buttons: the two-column split never cuts through them
    private static String lastSpectate = "";

    private static Component pickLabel() {
        var t = DeathCam.spectated();
        String n = t != null ? t.getName().getString() : lastSpectate;
        return Component.literal("Player: " + (n.isEmpty() ? "choose from list" : n) + "  \u25BC");
    }

    private static Component spectateLabel(boolean canSpec) {
        if (!canSpec) return Component.literal("Spectate (freecam only)");
        var t = DeathCam.spectated();
        return Component.literal(t != null ? "Stop spectating " + t.getName().getString() : "Spectate player");
    }

    private static Component killerLabel() {
        if (!DeathCamConfig.fightKiller) return Component.literal("Rematch difficulty: OFF");
        String[] names = {"Low", "Medium", "High", "Extreme"};
        return Component.literal("Rematch difficulty: " + names[Math.max(0, Math.min(3, DeathCamConfig.rematchLevel))]);
    }

    private static Component kitLabel() {
        return Component.literal("Kits  \u25B6");
    }

    private static Component toggleLabel(String name, boolean enabled) {
        return Component.literal(name + ": " + (enabled ? "ON" : "OFF"));
    }

    // ---- input / lifecycle --------------------------------------------------------------------------

    // A focused text box swallows key presses before the key binding system sees them, so we catch keys
    // here, before any widget does: first for rebinding, then for the menu key closing this screen.
    @Override
    public boolean keyPressed(KeyEvent event) {
        if (listening != null) {
            KeyMapping target = listening;
            listening = null;
            if (event.key() != InputConstants.KEY_ESCAPE && event.key() != InputConstants.UNKNOWN.getValue()) {
                if (target == DeathCam.returnKey() && Minecraft.getInstance().options.keyInventory.matches(event)) {
                    target.setKey(InputConstants.UNKNOWN); // same as the inventory key: just follow it, no double binding
                } else {
                    target.setKey(InputConstants.Type.KEYSYM.getOrCreate(event.key()));
                }
                KeyMapping.resetMapping();
                Minecraft.getInstance().options.save();
            }
            refreshKeyButtons();
            return true;
        }
        if (DeathCam.isMenuKey(event)) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return true;
    }

    @Override
    public void removed() {
        DeathCamConfig.save(); // one disk write instead of one per slider tick / keystroke
        super.removed();
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().gui.setScreen(parent);
    }
}
