package in.koreatech.koin.domain.community.article.model;

import java.util.Set;

public final class SchoolNotice {
    public static final Set<Integer> BOARD_IDS = Set.of(5, 6, 7, 8, 12, 13);
    // 이관한 학교 공지는 기존 MySQL ID를 유지한다.
    public static final int FIRST_D1_ID = 1_000_000_000;

    private SchoolNotice() {
    }
}
