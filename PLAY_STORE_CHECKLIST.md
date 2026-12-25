# Play Store 출시 체크리스트 (PhotoCleaner)

## 필수 (출시 전)
- [x] `applicationId`를 고유 패키지명으로 변경 (`com.ahbiyout.photocleaner` 적용 완료)
- [ ] 릴리스 서명 설정(Play App Signing / 업로드 키)
  - 로컬: `keystore.properties` (`keystore.properties.example` 참고)
  - CI: `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`
  - 업로드 키 생성 예:
    `keytool -genkeypair -v -keystore upload-keystore.jks -keyalg RSA -keysize 2048 -validity 10000 -alias upload`
- [x] AAB(`bundleRelease`) 빌드 확인 (GitHub Actions에서 매 빌드 생성)
- [x] `versionCode` / `versionName` 릴리스 정책 확정 (`3` / `1.1.1`, 업로드마다 versionCode 증가)
- [ ] 개인정보처리방침 URL 준비 (`PRIVACY_POLICY.md` 초안 기반)
  - 게시본 준비됨: `docs/privacy.html` (GitHub Pages에서 `/docs` 활성화 후 URL 확정)
- [ ] Play Console 데이터 보안(Data Safety) 작성
- [ ] 사진/동영상 권한 사용 목적 설명(권한 선언/정책 준수)
- [ ] 스토어 등록정보(앱 이름, 설명, 스크린샷, 아이콘, 연락처)
  - 에셋 준비됨: `store-assets/icon-512.png`, `store-assets/feature-graphic.png` (1024x500)
  - 문구 초안: `store-assets/STORE_LISTING.md`
- [ ] 콘텐츠 등급 설문 완료
- [ ] 실기기 테스트(Android 13/14 부분 접근 포함)

- [x] 16 KB 페이지 크기 대응 (네이티브 라이브러리 없음, CI 점검 단계 포함)

## 권장
- [x] `targetSdk` 최신 정책 충족 (`compileSdk/targetSdk 36`, 2026-08-31 Play 요구사항)
- [x] R8/Proguard 릴리스 검증 (release: minify+shrinkResources, CI AAB 빌드 통과)
- [ ] 대용량 라이브러리/동영상 많은 기기 성능 테스트
- [ ] 저장공간 부족/권한 거부/취소/삭제 실패 UX 점검
- [ ] 앱 삭제 시 앱 내부 데이터(휴지통/작업공간/캐시) 안내 강화
- [ ] 크래시 리포팅/로그 수집 정책 결정
- [x] 오픈소스 라이선스 고지 (`THIRD_PARTY_NOTICES.md`)

## 현재 구현 메모
- 권한: `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, `READ_MEDIA_VISUAL_USER_SELECTED` (Android 13+), `READ_EXTERNAL_STORAGE` (Android 12 이하)
- 삭제: MediaStore 시스템 확인/흐름 사용
- 휴지통/작업공간: 앱 내부 저장소에 복사본/인덱스 저장
- 생성물: GIF(`Pictures/PhotoCleaner`), MP4(`Movies/PhotoCleaner`)
- 메타데이터 수정·삭제: 원본 유지, 사진(JPEG/PNG/WebP)은 `Pictures/PhotoCleaner`, 동영상(MP4/MOV/M4V)은 `Movies/PhotoCleaner`에 새 사본 저장. 전체 삭제 시 GPS 포함 메타데이터 제거, 수정 시에도 GPS/XMP 제거
