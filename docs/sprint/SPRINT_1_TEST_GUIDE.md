# Sprint 1 test guide
1. Checkout feature/sprint-1-dictionary. Use root README to run local PostgreSQL + backend and Android development build.
2. GET http://127.0.0.1:8080/api/v1/levels: demo level with 20 words. Swagger is local only. Search /api/v1/words?keyword=学习 or hoc%20tap: one result (学习). Searching xuexi returns 学习 and 学校 because pinyin search is literal substring.
3. Home → library → demo level → topic Học tập → list → detail. Search Vietnamese without accents, pinyin without marks, Hanzi. Test no-match, clear, and backend stopped (retry after restart). CTA leads to account-required notice; no pretend sign-in.
4. Backend integration tests verify draft isolation, bad UUID, pagination, literal search, read-only security. Mobile component tests cover rendering API row, click, empty/error/retry, search state. Pipeline unit tests validate raw fixture shape. CI checks builds/types/lint. Android native end-to-end and iOS still require device test; no APK produced.
5. Do not use demo DB as production database. No 504-word scraped dataset, audio, stroke data, real credentials or user progress.
