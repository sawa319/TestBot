package ai.venice.dlsbot

object Config {
    const val W = 960
    const val H = 540
    const val HALF_W = W / 2
    const val HALF_H = H / 2

    // HUD — toạ độ đo trên 960x540
    const val PAUSE_X = 35;   const val PAUSE_Y = 32
    const val REPLAY_X = 932; const val REPLAY_Y = 32
    const val SCORE_L = 145;  const val SCORE_T = 18
    const val SCORE_W = 72;   const val SCORE_H = 30
    const val TIMER_X = 300;  const val TIMER_Y = 32

    const val STICK_X = 148;  const val STICK_Y = 410;  const val STICK_R = 55
    const val BTN_A_X = 900;  const val BTN_A_Y = 462;  const val BTN_R = 42
    const val BTN_B_X = 778;  const val BTN_B_Y = 462
    const val BTN_C_X = 888;  const val BTN_C_Y = 365

    // Minimap (full-res)
    const val MAP_L = 425; const val MAP_T = 358
    const val MAP_R = 527; const val MAP_B = 472

    // ROI sân
    const val PITCH_T = 48

    // Nhịp & cooldown (ms)
    const val LOOP_MS = 95L
    const val ACTION_CD = 350L
    const val STICK_CD = 150L
    const val OCR_MS = 500L

    // Ngưỡng logic
    const val POSSESS_D = 45f
    const val CONTEST_D = 60f
    const val SHOOT_D = 260f
    const val TACKLE_D = 40f
    const val KIT_DIST = 38f          // khoảng cách Lab tối đa để coi là đúng kit
    const val MIN_BLOB = 30
    const val MAX_BLOB = 240
}