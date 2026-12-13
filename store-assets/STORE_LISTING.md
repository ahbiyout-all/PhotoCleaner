# 스토어 등록 문구 초안 (PhotoCleaner)

> Play Console 등록 시 참고용 초안입니다. 실제 기능/버전과 최종 대조 후 사용하세요.
> 에셋: `icon-512.png` (512x512), `feature-graphic.png` (1024x500)

## 앱 이름
PhotoCleaner - 사진 정리

## 짧은 설명 (한국어, 80자 이내)
중복·유사·흐린 사진과 동영상을 스캔해 정리하고, GIF/MP4도 만들 수 있습니다.

## 긴 설명 (한국어 초안)
사진첩이 지저분하게 쌓였다면 PhotoCleaner로 깔끔하게 정리하세요.

■ 중복·유사 사진·동영상 정리
- 완전 중복(SHA-256)과 유사 사진(dHash)을 그룹으로 보여줍니다
- 흐린 사진만 따로 모아 가장 흐릿한 것부터 확인할 수 있습니다
- 동영상 포함 스캔을 켜면 동영상 중복도 찾을 수 있습니다

■ 안전하게 지우기 (휴지통)
- 바로 삭제하지 않고 앱 휴지통에 보관합니다 (기본 30일, 설정 변경 가능)
- 보관 기간 안에 복원하거나, 직접 영구 삭제할 수 있습니다
- 만료된 항목은 자동으로 정리됩니다

■ 임시 작업공간
- 선택한 사진·현재 앨범·폴더를 복사본으로 가져와 원본은 건드리지 않습니다
- 작업공간에서 순서를 바꾸고 선택한 항목만 골라 GIF/MP4로 만들 수 있습니다

■ GIF/MP4 만들기
- 선택한 사진으로 움직이는 GIF를 만듭니다
- 연속으로 찍은 사진을 자동으로 찾아 한 묶음으로 합칠 수 있습니다

■ 편한 필터와 기록
- 날짜·앨범·크기·검색·스크린샷 제외 등 다양한 필터 제공
- 정리 리포트를 텍스트/CSV로 내보낼 수 있습니다

모든 사진 분석은 기기 안에서 처리되며, 사진이 외부 서버로 업로드되지 않습니다.

## Short description (English)
Find duplicate, similar and blurry photos & videos, clean safely, and create GIF/MP4.

## Full description (English draft)
PhotoCleaner helps you tidy a messy photo library.

■ Duplicate / similar cleanup
- Exact duplicates (SHA-256) and similar photos (dHash) grouped for review
- Blurry photos highlighted and sorted blurriest-first
- Optional video scanning to find duplicate videos

■ Safe deletion with trash
- Deleted items are kept in an in-app trash (default 30 days) and can be restored
- Expired items are purged automatically

■ Temporary workspace
- Copy selected photos, a whole album, or a folder; originals stay untouched
- Reorder copies and create GIF/MP4 from a selected subset

■ GIF/MP4 creation
- Turn selected photos into animated GIF/MP4 files
- Auto-detect consecutive shots and combine them

■ Filters & reports
- Filter by date, album, size, blur, screenshots and name search
- Export a cleanup report as text/CSV

All analysis runs on-device. Your photos are not uploaded to a server.

## 스크린샷 준비 목록 (실기기 캡처 후 교체)
1. 메인 스캔 결과 (중복 그룹)
2. 전체 사진/필터 화면
3. 미리보기(흐림 점수·확대)
4. 임시 작업공간 전체화면
5. 휴지통 화면
6. GIF/MP4 만들기 전 선택 화면

## 데이터 보안 답변 초안 (Play Console 참고)
- 네트워크/광고/분석 SDK: 없음 (INTERNET 권한 미선언)
- 외부 서버 전송: 없음 (기기 내 처리)
- 기기 내 저장: 스캔 캐시, 설정, 삭제 기록, 휴지통/작업공간 복사본(앱 내부 저장소)
- 삭제 방법: 앱 내 초기화/비우기 메뉴, 앱 삭제 시 내부 데이터 정리

## 릴리스 노트 템플릿
### 1.0.0
- 첫 출시: 중복·유사·흐림 사진 정리, 휴지통(30일), 임시 작업공간, GIF/MP4 생성
