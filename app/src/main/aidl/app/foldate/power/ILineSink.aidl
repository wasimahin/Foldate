// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.power;

/** Lines of the phone's fold log, sent from Foldate's Shizuku helper to the app. */
oneway interface ILineSink {
    void onLine(String line);
    void onEnd(String why);
}
