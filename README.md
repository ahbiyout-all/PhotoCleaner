# 사진 정리 앱 (PhotoCleaner)

Android 기기에 저장된 사진을 **중복·유사 사진 기준으로 비교·분석**하고, **미리보기 후 확인 삭제**하는 네이티브 앱입니다.

## 기능

- MediaStore로 기기 내 이미지 읽기 (수량 제한 없음)
- 완전 중복 감지: 크기+부분 해시로 후보를 좁힌 뒤 전체 SHA-256 비교
- 유사 사진 감지: 9x8 차분 해시(dHash) + 밴딩(청크 버킷) 연결 요소 묶기 (임계값 3/5/8/12 설정 가능, 전체 쌍 비교 없음)
- 스캔 최적화: 캐시 재사용, 시스템 썸네일 해시, 기기 코어 수에 맞춘 병렬 처리(2~8), 배치 단위 진행률, 스캔 취소 가능
- EXIF 분석: 카메라 모델, 촬영 시각, ISO, 조리개, 노출 (미리보기를 눌렀을 때만 읽음)
- 그룹별 미리보기 → 사진 선택 → 확인 대화상자 → 휴지통 이동(최대 30일 보관)
- Android 11(API 30)+에서는 `MediaStore.createDeleteRequest`로 시스템 삭제 확인 창 사용
- 삭제한 사진은 앱 전용 휴지통에 보관(7/30/60일 선택) 후 자동 완전 삭제 (복원/완전 삭제/비우기/최근 이동 되돌리기 가능)
  - 휴지통 파일은 앱 전용 저장소에 보관되어 갤러리에는 표시되지 않으며, 앱을 열거나 스캔할 때 만료 항목이 정리됩니다.
- 해시 결과를 전용 캐시 파일(`hash_cache.bin`)에 저장 → 파일이 바뀌지 않으면 재스캔 시 재계산 생략, 파일이 깨져도 다음 스캔에서 자동 복구
- 설정/초기화: 유사도 임계값, 휴지통 보관 기간, 필터/선택 초기화, 스캔 결과/캐시/삭제기록/오류기록 초기화
- 파일명 검색, 완전중복/유사 필터, 앨범(폴더) 필터, 최신순/용량순/이름순/길이순/형식순 정렬(현재 값을 보여주는 드롭다운)
- 기간(전체/오늘/7일/30일), 선택한 것만 보기 필터와, `필터` 버튼 뒤의 고급 필터(스크린샷 제외/스크린샷만, 크기 1MB+/5MB+/10MB+, 선명도 전체/흐린 사진만/선명한 사진만, 미디어 종류, 동영상 형식)
- 삭제 성공·실패 기록을 앱에서 확인 가능 (최근 100건)
- 오류 기록: 스캔·삭제·작업공간·GIF·MP4 실패 시 예외 요약을 경로/URI 마스킹 후 기기 내부에 최근 50건 보관, 설정에서 확인·공유·비우기 가능 (자동 전송 없음)
- i18n: UI의 정적 레이블과 동적 템플릿·Toast·공유 시트·접근성 설명, 필터 enum 라벨, 스캔 단계·ViewModel 상태 메시지·데이터 계층 오류 메시지, 정리 리포트/CSV 형식 라벨을 `strings.xml` 리소스(372개)로 관리
- 그룹별/보이는 그룹 전체 "추천 1장(최대 용량·해상도) 유지하고 나머지 선택" 버튼, 썸네일은 30장씩 더보기로 표시
- 스크린샷 제외/스크린샷만, 동영상 형식 필터(MP4/3GP/MKV/MOV/WebM/AVI/TS/WMV) 토글, 스캔 완료 시 아낄 수 있는 용량 통계, 보이는 사진 전체 선택/해제
- 흐림 감지(라플라시안 분산 600점 미만 기준, 흐린 사진만 보기 시 점수 낮은 순 정렬, 미리보기에서 점수 확인)
- 전체 사진 보기 모드(2열 큰 썸네일 그리드, 파일명·앨범·기간·정렬 필터 적용, 선택 삭제 가능)
- 상단 메뉴 접기/펼치기(기본은 접힘, 선택은 저장되어 다음 실행에도 유지), 선택 개수 표시/전체 선택/추천 선택/되돌리기, 선택 체크 표시
- 임시 작업공간: 선택한 사진, 현재 앨범, 또는 기기 폴더(SAF)를 앱 전용 저장소로 복사한 뒤
  복사본으로 GIF/MP4 만들기 또는 갤러리에서 보이는 전용 완료 폴더의 날짜/작업별 하위 폴더(`Pictures/PhotoCleaner/완료작업/<날짜>/<작업-시각>`·`Movies/PhotoCleaner/완료작업/<날짜>/<작업-시각>`)로 저장
  (원본 보호, 복사 중 중지 가능, 복사 완료 후 다음 작업 버튼 표시, 작업공간 비우기)
- 선택한 사진으로 줌 효과가 들어간 움직이는 GIF 만들기 (사진 폴더에 저장, 무한 반복)
- 선택한 사진으로 MP4 동영상 만들기 (`MediaCodec`/`MediaMuxer`, Movies/PhotoCleaner에 저장)
- 메타데이터 수정·삭제: 미리보기의 `메타데이터` 버튼에서 사진(JPEG/PNG/WebP)은 촬영일·설명·카메라 모델 수정 또는 GPS 포함 전체 메타데이터 삭제, 동영상(MP4/MOV/M4V)은 촬영일·제목 수정 또는 전체 메타데이터 삭제 후 새 사본 저장(원본 유지, 사진 `Pictures/PhotoCleaner`·동영상 `Movies/PhotoCleaner`, 중복 이름 `_1`/`_2`, 처리 중 중지 가능, 결과 검증 및 실패 시 오류 기록)
- 연속 사진 찾기: 시간 간격·장면이 비슷한 연속 촬영 묶음을 골라 GIF 만들 대상으로 자동 선택
  (묵음별 썸네일 미리보기, 여러 묶음 합치기, 묶음 내 사진별 포함/제외 편집)
- 스캔 단계 표시 (썸네일 해시 중 / 전체 해시 확인 중)

## 빌드 방법

1. Android Studio를 설치합니다: https://developer.android.com/studio
2. Android Studio에서 **File → Open** → 이 폴더(`PhotoCleaner`) 선택
3. Gradle 동기화 후 **Build → Generate Signed Bundle / APK** 또는 실행 버튼으로 기기에 설치

> Gradle wrapper 8.11.1이 포함되어 있으며, push할 때마다 GitHub Actions CI에서
> 단위 테스트·Robolectric UI 스모크 테스트·lint·debug APK·release AAB 빌드를 검증합니다.
> 로컬에 Java/Gradle/Android SDK가 없어도 CI 결과를 확인할 수 있습니다.

## 모바일에서 빌드하기 (GitHub Actions)

PC에 Android Studio가 없어도 **폰 브라우저만으로 APK**를 받을 수 있습니다.

1. GitHub에 새 저장소를 만들고 이 `PhotoCleaner` 폴더 전체를 업로드합니다.
2. 저장소의 **Actions** 탭 → 왼쪽의 **Build Android APK** → **Run workflow**를 누릅니다.
   (`main`/`master`에 push해도 자동으로 빌드됩니다.)
3. 빌드가 끝나면 실행 결과 페이지의 **Artifacts → photo-cleaner-debug**를 눌러 ZIP을 다운로드합니다.
4. ZIP 안의 `app-debug.apk`를 폰으로 옮겨 설치합니다.
   - 설치 시 "출처를 알 수 없는 앱" 허용을 켜야 합니다.

> 이 워크플로는 JDK 17과 Gradle 8.11.1(`setup-gradle`), Android SDK 36을 준비한 뒤 wrapper로 테스트·lint·빌드를 실행합니다. 실패 시 테스트/lint 리포트와 GitHub 주석을 남깁니다.

## Termux에서 GitHub 업로드 (토큰 없이 SSH)

`push_to_github.sh`는 Personal Access Token을 요구하지 않습니다. SSH 키를 사용합니다.

```bash
pkg install -y git openssh unzip
bash push_to_github.sh
```

- 처음 실행 시 SSH 키를 만들고 공개키를 보여줍니다.
- https://github.com/settings/ssh/new 에 공개키를 등록한 뒤 Enter를 누르면 push됩니다.
- 이미 `~/gh`에 clone된 저장소가 있으면 그걸 사용하고, 소스는 `~/project/PhotoCleaner`나 ZIP에서 자동으로 찾습니다.

## 테스트

```bash
./gradlew test      # JVM 단위 테스트 + Robolectric Compose UI 스모크 테스트
```

Android 클래스 없이 검증할 수 있도록 `Grouping`·필터 상태 전환·오류 리포트 포맷·완료 폴더 이름 할당은 순수 함수로 분리되어 있습니다. `MainActivitySmokeTest`는 Robolectric으로 실제 Compose 화면의 상단 바·스캔 버튼·메뉴 펼침/접힘과 정렬 드롭다운의 리소스 라벨 표시·선택을 검증합니다. `TrashRepositoryTest`는 휴지통 인덱스의 동영상 메타데이터 보존과 레거시 인덱스 기본값 처리를 확인합니다. `MetadataFormatTest`·`PhotoMetadataStripperTest`·`Mp4MetadataEditorTest`는 촬영일 형식/MP4 시각 변환, JPEG/PNG/WebP 메타데이터 제거, MP4/MOV 메타데이터 읽기·수정·삭제와 청크 오프셋 보정을 JVM에서 검증합니다.

## 권한

- Android 14+: `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, `READ_MEDIA_VISUAL_USER_SELECTED` (일부 접근)
- Android 13: `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`
- Android 12 이하: `READ_EXTERNAL_STORAGE` (최대 SDK 32)
- Android 9 이하: `WRITE_EXTERNAL_STORAGE` (최대 SDK 28)

## 알려진 제한

- API 29 이하에서는 앱이 직접 `ContentResolver.delete()`를 호출하므로, 일부 제조사/경로에서는 삭제가 거부될 수 있습니다.
- 유사도 비교는 썸네일 기반이므로 회전/크롭된 사진은 완전히 같은 그룹으로 묶이지 않을 수 있습니다.
- 최초 스캔에는 시간이 걸리지만, 이후에는 캐시 덕분에 훨씬 빠릅니다(진행률 표시됨).
- 스캔 취소는 코루틴 취소로 처리되며, 중간에 취소되면 캐시는 저장되지 않습니다.
- 사진이 매우 많은 경우에도 제한 없이 스캔하지만, 초기 스캔 시간은 사진 수에 비례합니다.
- 메타데이터 수정·삭제는 사진 JPEG/PNG/WebP와 동영상 MP4/MOV/M4V만 지원합니다(GIF/HEIC·기타 동영상 형식은 안내 후 미지원). 수정본에는 입력한 필드(사진: 촬영일·설명·카메라 모델, 동영상: 촬영일·제목)만 새로 기록되며 기존 EXIF·GPS·XMP·동영상 메타데이터는 제거됩니다(사진 방향 정보는 올바른 표시를 위해 유지).

## Play 스토어 출시 준비 (진행 중)
- 출시 체크리스트: `PLAY_STORE_CHECKLIST.md`
- 개인정보처리방침 초안: `PRIVACY_POLICY.md`
- 앱 내 `안내` 메뉴에서 권한/저장 동작 요약 확인 가능
