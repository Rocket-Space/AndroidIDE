/************************************************************************************
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * AndroidIDE is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 *
 **************************************************************************************/
package com.itsaky.androidide.utils;

public final class NativeSearch {

  private static final boolean AVAILABLE;

  static {
    boolean available;
    try {
      System.loadLibrary("androidide_search");
      available = true;
    } catch (Throwable err) {
      available = false;
    }
    AVAILABLE = available;
  }

  private NativeSearch() {}

  public static boolean isAvailable() {
    return AVAILABLE;
  }

  public static native Object[] search(String[] dirs, String[] exts, String query);

  public static native void cancelActiveSearches();
}
