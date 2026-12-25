/*
 * Pixel Depths, a keypad version of Shattered Pixel Dungeon
 * Copyright (C) 2026 djmcc34
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 */

package com.shatteredpixel.shatteredpixeldungeon.ui;

import com.badlogic.gdx.Input;
import com.shatteredpixel.shatteredpixeldungeon.Dungeon;
import com.shatteredpixel.shatteredpixeldungeon.actors.Char;
import com.shatteredpixel.shatteredpixeldungeon.scenes.CellSelector;
import com.shatteredpixel.shatteredpixeldungeon.scenes.GameScene;
import com.shatteredpixel.shatteredpixeldungeon.scenes.PixelScene;
import com.shatteredpixel.shatteredpixeldungeon.tiles.DungeonTilemap;
import com.shatteredpixel.shatteredpixeldungeon.windows.WndTextInput;
import com.watabou.input.ControllerHandler;
import com.watabou.input.KeyEvent;
import com.watabou.input.PointerEvent;
import com.watabou.noosa.Camera;
import com.watabou.noosa.ColorBlock;
import com.watabou.noosa.Game;
import com.watabou.noosa.Gizmo;
import com.watabou.noosa.PointerArea;
import com.watabou.noosa.Visual;
import com.watabou.noosa.ui.Component;
import com.watabou.utils.Point;
import com.watabou.utils.PointF;
import com.watabou.utils.RectF;
import com.watabou.utils.Signal;

import java.util.ArrayList;

/**
 * Makes every screen work without touch. Arrows move a frame between the things that can be tapped,
 * and the center key taps the framed one. While the player picks a target, the frame moves over the map.
 */
public class KeyFocus implements Signal.Listener<KeyEvent> {

	/** A window that wants the frame on a particular button when it opens. */
	public interface Preferred {
		Button preferred();
	}

	private static final float REPEAT_FIRST = 0.4f, REPEAT_NEXT = 0.12f;

	private enum Mode { PLAY, BUTTONS, TARGET }

	/** Something that can be tapped: a touch area, or a row in a list that handles its own taps. */
	private static class Spot {
		PointerArea area;
		ScrollPane pane;
		Component row;

		boolean same( Spot other ) {
			return other != null && area == other.area && row == other.row;
		}

		//in screen pixels, also when scrolled out of view
		RectF rect() {
			if (row != null) return onScreen( row.camera(), row.left(), row.top(), row.width(), row.height() );
			Visual v = area.target;
			return onScreen( v.camera(), v.x, v.y, v.width(), v.height() );
		}
	}

	private static Spot spot;
	private static boolean roaming; //the frame is on the buttons around the map
	private static int target = -1;
	private static boolean targeting;
	private static int heldKey, heldX, heldY;
	private static float repeatIn;
	private static boolean pressing;

	public static void install() {
		if (KeyEvent.filter == null) KeyEvent.filter = new KeyFocus();
	}

	private static PixelScene scene() {
		return Game.scene() instanceof PixelScene ? (PixelScene) Game.scene() : null;
	}

	private static Mode mode() {
		PixelScene scene = scene();
		if (scene == null) return Mode.PLAY;
		if (!(scene instanceof GameScene) || scene.topWindow() != null) return Mode.BUTTONS;
		if (Dungeon.hero == null || !Dungeon.hero.isAlive()) return Mode.BUTTONS;
		if (GameScene.choosingCell()) return Mode.TARGET;
		return roaming ? Mode.BUTTONS : Mode.PLAY;
	}

	//key codes are the phone's own
	private static int[] direction( int key, boolean diagonals ) {
		switch (key) {
			case Input.Keys.UP: case Input.Keys.NUM_2: return new int[]{ 0, -1 };
			case Input.Keys.DOWN: case Input.Keys.NUM_8: return new int[]{ 0, 1 };
			case Input.Keys.LEFT: case Input.Keys.NUM_4: return new int[]{ -1, 0 };
			case Input.Keys.RIGHT: case Input.Keys.NUM_6: return new int[]{ 1, 0 };
		}
		if (diagonals) switch (key) {
			case Input.Keys.NUM_1: return new int[]{ -1, -1 };
			case Input.Keys.NUM_3: return new int[]{ 1, -1 };
			case Input.Keys.NUM_7: return new int[]{ -1, 1 };
			case Input.Keys.NUM_9: return new int[]{ 1, 1 };
		}
		return null;
	}

	private static boolean center( int key ) {
		return key == Input.Keys.CENTER || key == Input.Keys.ENTER || key == Input.Keys.NUM_5;
	}

	@Override
	public boolean onSignal( KeyEvent event ) {
		if (!event.pressed && event.code == heldKey) heldKey = 0;
		if (pressing && !event.pressed && center( event.code )) {
			release();
			return true;
		}

		//typing needs its digits
		if (scene() != null && scene().topWindow() instanceof WndTextInput) return false;

		Mode mode = mode();
		if (event.code == Input.Keys.STAR) {
			if (event.pressed && scene() instanceof GameScene && mode != Mode.TARGET && scene().topWindow() == null) {
				roaming = !roaming;
				if (roaming) spot = null;
			}
			return true;
		}
		if (mode == Mode.PLAY) return false;

		if (roaming && mode == Mode.BUTTONS && event.code == Input.Keys.BACK && scene().topWindow() == null) {
			if (event.pressed) roaming = false;
			return true;
		}

		int[] dir = direction( event.code, mode == Mode.TARGET );
		if (dir != null) {
			if (event.pressed) {
				heldKey = event.code;
				heldX = dir[0];
				heldY = dir[1];
				repeatIn = REPEAT_FIRST;
				move( mode );
			}
			return true;
		}
		if (center( event.code )) {
			if (event.pressed) {
				if (mode == Mode.TARGET) {
					if (target != -1) GameScene.handleCell( target );
				} else {
					press();
				}
			}
			return true;
		}
		return false;
	}

	//called once each frame
	public static void update() {
		Mode mode = mode();
		if (mode == Mode.TARGET) {
			if (!targeting) firstTarget();
		} else {
			target = -1;
		}
		targeting = mode == Mode.TARGET;
		if (heldKey != 0 && mode != Mode.PLAY && (repeatIn -= Game.elapsed) <= 0) {
			repeatIn = REPEAT_NEXT;
			move( mode );
		}
	}

	private static void move( Mode mode ) {
		if (mode == Mode.TARGET) moveTarget();
		else moveSpot();
	}

	// *** Targets on the map ***

	private static void firstTarget() {
		target = Dungeon.hero.pos;
		Char enemy = Dungeon.hero.visibleEnemies() > 0 ? Dungeon.hero.visibleEnemy( 0 ) : null;
		if (enemy != null) target = enemy.pos;
		showTarget();
	}

	private static void moveTarget() {
		if (target == -1) return;
		int w = Dungeon.level.width();
		int x = target % w + heldX, y = target / w + heldY;
		if (x < 0 || y < 0 || x >= w || y >= Dungeon.level.height()) return;
		target = x + y * w;
		showTarget();
	}

	private static void showTarget() {
		int w = Dungeon.level.width();
		Camera.main.panTo( new PointF( (target % w + 0.5f) * DungeonTilemap.SIZE, (target / w + 0.5f) * DungeonTilemap.SIZE ), 5f );
	}

	// *** Buttons ***

	private static ArrayList<Spot> spots( ArrayList<ScrollPane> panes ) {
		ArrayList<Spot> found = new ArrayList<>();
		Window top = scene().topWindow();
		ArrayList<PointerArea> areas = new ArrayList<>();
		for (Signal.Listener<PointerEvent> l : PointerEvent.listeners()) {
			if (!(l instanceof PointerArea) || l instanceof CellSelector) continue;
			PointerArea area = (PointerArea) l;
			if (!area.isActive() || area.parent == null || !area.parent.isVisible() || windowOf( area ) != top) continue;
			if (area.parent instanceof ScrollPane) panes.add( (ScrollPane) area.parent );
			else areas.add( area );
		}
		for (PointerArea area : areas) {
			Spot s = new Spot();
			s.area = area;
			if (area.target.camera() == null) continue;
			for (ScrollPane p : panes) if (p.content().camera == area.target.camera()) s.pane = p;
			RectF r = s.rect();
			if (r.width() < 4 || r.height() < 4) continue;
			//big areas only catch stray taps; see press()
			if (r.width() * r.height() > Game.width * Game.height * 0.5f) continue;
			if (s.pane == null && (r.right <= 0 || r.bottom <= 0 || r.left >= Game.width || r.top >= Game.height)) continue;
			found.add( s );
		}
		for (ScrollPane p : panes) {
			if (!p.hasRows()) continue;
			for (Component row : p.content().components()) {
				if (row instanceof Button || row instanceof ScrollingGridPane.GridHeader || !row.isVisible() || row.height() < 4) continue;
				Spot s = new Spot();
				s.pane = p;
				s.row = row;
				found.add( s );
			}
		}
		return found;
	}

	private static Window windowOf( Gizmo g ) {
		for (Gizmo p = g; p != null; p = p.parent) if (p instanceof Window) return (Window) p;
		return null;
	}

	//the framed spot if it is still there, else the window's preferred button, else the first one in reading order
	private static Spot current( ArrayList<Spot> spots ) {
		Spot best = null;
		RectF bestRect = null;
		boolean bottomFirst = scene() instanceof GameScene && scene().topWindow() == null;
		for (Spot s : spots) {
			if (s.same( spot )) return spot = s;
			RectF r = s.rect();
			boolean icon = isIcon( s ), bestIcon = best != null && isIcon( best );
			if (best == null || bestIcon && !icon
					|| bestIcon == icon && ((bottomFirst ? r.bottom > bestRect.bottom + 4 : r.top < bestRect.top - 4)
					|| Math.abs( bottomFirst ? r.bottom - bestRect.bottom : r.top - bestRect.top ) <= 4 && r.left < bestRect.left)) {
				best = s;
				bestRect = r;
			}
		}
		Window top = scene().topWindow();
		if (top instanceof Preferred) for (Spot s : spots) {
			if (s.area != null && s.area.parent == ((Preferred) top).preferred()) return spot = s;
		}
		return spot = best;
	}

	private static boolean isIcon( Spot s ) {
		return s.area != null && s.area.parent instanceof IconButton;
	}

	private static void moveSpot() {
		ArrayList<ScrollPane> panes = new ArrayList<>();
		ArrayList<Spot> spots = spots( panes );
		Spot from = current( spots );

		//plain text that is longer than its window scrolls first
		if (heldY != 0) for (ScrollPane p : panes) {
			boolean text = true;
			for (Spot s : spots) if (s.pane == p) text = false;
			if (text && p.scrollBy( heldY * p.height() * 0.6f )) return;
		}
		if (from == null) return;

		if (heldX != 0 && from.area != null && from.area.parent instanceof OptionSlider) {
			((OptionSlider) from.area.parent).step( heldX );
			return;
		}

		RectF a = from.rect();
		Spot best = null;
		float bestScore = Float.MAX_VALUE;
		for (Spot s : spots) {
			if (s == from) continue;
			RectF b = s.rect();
			float ahead, gap, aside, off;
			if (heldX != 0) {
				ahead = heldX * ((b.left + b.right) - (a.left + a.right)) / 2;
				gap = heldX > 0 ? b.left - a.right : a.left - b.right;
				aside = Math.max( b.top - a.bottom, a.top - b.bottom );
				off = Math.abs( (b.top + b.bottom) - (a.top + a.bottom) ) / 2;
			} else {
				ahead = heldY * ((b.top + b.bottom) - (a.top + a.bottom)) / 2;
				gap = heldY > 0 ? b.top - a.bottom : a.top - b.bottom;
				aside = Math.max( b.left - a.right, a.left - b.right );
				off = Math.abs( (b.left + b.right) - (a.left + a.right) ) / 2;
			}
			//must really lie that way, not just stick out a little
			if (ahead <= 2 || gap < -Math.min( heldX != 0 ? b.width() : b.height(), heldX != 0 ? a.width() : a.height() ) / 2) continue;
			//sideways moves stay in the row
			if (heldX != 0 && aside >= 0) continue;
			float score = Math.max( 0, gap ) + 3 * Math.max( 0, aside ) + 0.3f * off;
			//small corner icons only when nothing better lies that way
			if (heldY != 0 && isIcon( s ) && !isIcon( from )) score += Game.width / 2f;
			if (score < bestScore) {
				bestScore = score;
				best = s;
			}
		}
		if (best == null) {
			if (heldY != 0 && from.pane != null) from.pane.scrollBy( heldY * from.pane.height() * 0.6f );
			return;
		}
		spot = best;
		if (best.pane != null) {
			float topEdge = best.row != null ? best.row.top() : best.area.target.y;
			float size = best.row != null ? best.row.height() : best.area.target.height();
			best.pane.show( topEdge, size );
		}
	}

	private static void press() {
		Spot s = current( spots( new ArrayList<ScrollPane>() ) );
		//nothing to choose: tap the middle, for the screens that wait for any tap
		int x = Game.width / 2, y = Game.height / 2;
		if (s != null) {
			RectF r = s.rect();
			x = (int) ((r.left + r.right) / 2);
			y = (int) ((r.top + r.bottom) / 2);
		}
		pressing = true;
		pointer( x, y, PointerEvent.Type.DOWN );
	}

	private static int pressX, pressY;

	private static void pointer( int x, int y, PointerEvent.Type type ) {
		pressX = x;
		pressY = y;
		PointerEvent.addPointerEvent( new PointerEvent( x, y, ControllerHandler.CONTROLLER_POINTER_ID, type, PointerEvent.LEFT ) );
	}

	private static void release() {
		pressing = false;
		roaming = false;
		pointer( pressX, pressY, PointerEvent.Type.UP );
	}

	// *** The frame ***

	//drawing buffers don't outlive their scene
	private static ColorBlock line;
	private static PixelScene lineScene;

	private static RectF onScreen( Camera c, float x, float y, float w, float h ) {
		Point a = c.cameraToScreen( x, y );
		Point b = c.cameraToScreen( x + w, y + h );
		return new RectF( a.x, a.y, b.x, b.y );
	}

	public static void draw() {
		Mode mode = mode();
		RectF r = null;
		if (mode == Mode.TARGET && target != -1) {
			int w = Dungeon.level.width();
			r = onScreen( Camera.main, target % w * DungeonTilemap.SIZE, target / w * DungeonTilemap.SIZE, DungeonTilemap.SIZE, DungeonTilemap.SIZE );
		} else if (mode == Mode.BUTTONS) {
			Spot s = current( spots( new ArrayList<ScrollPane>() ) );
			if (s != null) r = s.rect();
		}
		if (r == null) return;
		if (lineScene != scene()) {
			lineScene = scene();
			line = new ColorBlock( 1, 1, 0xFFFFFFFF );
		}
		frame( r, 2, 0x000000 );
		frame( r, 0, 0xFFFF44 );
	}

	//2 pixels thick; grow is how far outside the rectangle it lies
	private static void frame( RectF r, int grow, int color ) {
		float left = Math.max( 0, r.left - grow ), top = Math.max( 0, r.top - grow );
		float right = Math.min( Game.width, r.right + grow ), bottom = Math.min( Game.height, r.bottom + grow );
		block( left, top, right - left, 2, color );
		block( left, bottom - 2, right - left, 2, color );
		block( left, top, 2, bottom - top, color );
		block( right - 2, top, 2, bottom - top, color );
	}

	private static void block( float x, float y, float w, float h, int color ) {
		float z = PixelScene.uiCamera.zoom;
		line.camera = PixelScene.uiCamera;
		line.x = (x - PixelScene.uiCamera.x) / z;
		line.y = (y - PixelScene.uiCamera.y) / z;
		line.size( w / z, h / z );
		line.hardlight( color );
		line.draw();
	}
}
