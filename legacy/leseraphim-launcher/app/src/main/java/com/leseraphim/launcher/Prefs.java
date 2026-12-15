package com.leseraphim.launcher;

/** 설정 키 모음 (모듈 설정 화면과 후킹 코드가 함께 사용) */
public final class Prefs {
    private Prefs() {}

    public static final String MODULE_PKG = "com.leseraphim.launcher";
    public static final String LAUNCHER_PKG = "com.android.launcher";
    public static final String FILE = "settings";

    // ── 애니메이션 ──
    /** 레이어 애니메이션 수정 — 모든 앱에 아이콘 가장자리 확장 적용 */
    public static final String LAYER_ANIM_FIX = "layer_anim_fix";
    /** 아이콘 등장(잠금 해제) 애니메이션 끄기 */
    public static final String DISABLE_UNLOCK_ANIM = "disable_unlock_anim";
    /** 앱 애니메이션 곡선 (0 = 기본) */
    public static final String APP_CURVE = "app_curve";
    public static final String[] CURVE_NAMES = {"기본", "부드럽게", "빠르게", "탄력 있게", "튀지 않게"};
    public static final String[] CURVE_DESC = {
            "순정 그대로",
            "조금 더 느리고 여유 있게 움직입니다",
            "더 짧고 경쾌하게 움직입니다",
            "끝에서 살짝 튕기는 느낌을 더합니다",
            "튕김 없이 매끄럽게 멈춥니다"};

    // ── 하단 바 ──
    /** 하단 바 아이콘 최대 개수 (순정 5) */
    public static final String HOTSEAT_MAX = "hotseat_max";
    public static final int HOTSEAT_DEFAULT = 5;

    // ── 폴더 ──
    /** 폴더 크기별 모서리 비율(%) — 키 뒤에 "3x1" 형식 */
    public static final String FOLDER_RADIUS_PREFIX = "folder_radius_";
    public static final String[] FOLDER_SIZES = {"1x1", "1x2", "2x1", "2x2", "3x1", "4x1", "2x3", "3x2", "4x2", "3x3", "4x3", "2x4", "4x4"};

    /** 자유 폴더 — 크기 조절 틀을 끌어 폴더 모양을 자유롭게 바꿈 */
    public static final String FREE_FOLDER = "free_folder";
    /** 자유 폴더에서 허용하는 크기 (가로, 세로) */
    public static final int[][] FREE_FOLDER_SPANS = {{1, 1}, {1, 2}, {2, 1}, {2, 2}, {3, 1}, {4, 1}, {2, 3}, {3, 2}, {4, 2}, {3, 3}, {4, 3}, {2, 4}, {4, 4}};

    // ── 검색창 ──
    /** 하단 검색창 길게 누르기 메뉴를 Google 검색창 꾸미기·검색 설정으로 */
    public static final String QSB_GOOGLE_CUSTOMIZE = "qsb_google_customize";
    /** 하단 검색창에서 연 Google 화면을 닫을 때 검색창으로 줄어드는 애니메이션 */
    public static final String QSB_ANIM = "qsb_anim";
    /** 하단 검색창을 켜고 끌 때 홈 화면 배치 초기화 경고·재배치 막기 */
    public static final String QSB_NO_RELAYOUT = "qsb_no_relayout";
    /** 하단 검색창을 원래 크기로 유지 */
    public static final String QSB_KEEP_SIZE = "qsb_keep_size";

    public static String folderKey(int spanX, int spanY) {
        return FOLDER_RADIUS_PREFIX + spanX + "x" + spanY;
    }
}
