/**
 * AI-02 행동 평가 전문가 설문(1~5점)을 Google Forms 로 만든다. 기준표: docs/research/ai-02-rating-form.md
 *
 * 쓰는 법: script.google.com → 새 프로젝트 → 이 파일 내용을 붙여넣기 → CLIPS 의 링크를 채우기 →
 * createRatingForm 실행(처음 한 번 Google 권한 허용) → 실행 로그에 나온 응답 링크를 평가자께 보낸다.
 *
 * 영상 링크는 평가자 계정에만 보기 권한을 준 Drive 링크를 쓴다("링크가 있는 모든 사용자" 공개 금지).
 * 응답자 이메일은 모으지 않는다.
 */

// 영상 하나 = 한 답변 1~2분. 링크가 비어 있는 항목은 설문에 넣지 않는다.
const CLIPS = [
  { id: 'clip01', url: '' },
  { id: 'clip02', url: '' },
  { id: 'clip03', url: '' },
  { id: 'clip04', url: '' },
  { id: 'clip05', url: '' },
  { id: 'clip06', url: '' },
];

// [항목, 1점 기준, 3점 기준, 5점 기준]
const ITEMS = [
  ['시선', '화면(카메라)을 거의 보지 않거나 자주 다른 곳을 본다', '가끔 벗어나지만 곧 돌아온다',
    '생각할 때 잠깐 외에는 화면을 안정적으로 본다'],
  ['고개 방향', '고개를 오래 숙이거나 옆으로 돌린 채 말한다', '가끔 숙이거나 돌리지만 길지 않다',
    '대체로 정면을 유지한다'],
  ['몸·고개 움직임', '고개나 몸을 계속 흔들어 산만하다', '가끔 흔들림이 보인다', '자세가 안정적이다'],
  ['손 습관', '얼굴·머리·안경을 자주 만진다', '한두 번 만진다', '거의 만지지 않는다'],
  ['표정', '굳어 있거나 찌푸린 표정이 이어진다', '대체로 무표정이다', '자연스럽고 상황에 맞는 표정이다'],
];
const OVERALL = ['비언어 종합', '비언어 때문에 답변 내용이 잘 안 들어온다', '보통', '비언어가 답변을 돕는다'];

function criteriaText(item) {
  return '1점: ' + item[1] + '\n3점: ' + item[2] + '\n5점: ' + item[3] + '\n(2·4점은 그 사이)';
}

function createRatingForm() {
  const form = FormApp.create('[AI 면접 도우미] 비언어 행동 평가 설문');
  form.setCollectEmail(false);
  form.setProgressBar(true);
  form.setDescription(
    '모의 면접 답변 영상을 보시고 비언어 행동을 1~5점으로 평가해 주세요. ' +
    '저희 서비스가 자동으로 세는 행동 지표가 전문가의 판단과 같은 방향인지 확인하는 데만 씁니다.\n\n' +
    '- 영상 속 인물은 팀원이며 이 평가에 쓰는 데 동의했습니다. 영상을 내려받거나 다른 곳에 공유하지 말아 주세요.\n' +
    '- 평가가 끝나면 영상 공유를 끊고 삭제합니다.\n' +
    '- 이름·연락처는 받지 않습니다.\n' +
    '- 말의 내용(논리·구조)은 평가하지 않습니다. 보이는 행동만 봐 주세요.');

  // 1. 평가자 정보
  form.addMultipleChoiceItem().setTitle('역할').setChoiceValues(['컨설턴트', '프로', '기타']).setRequired(true);
  form.addMultipleChoiceItem().setTitle('면접 평가(면접관·코칭) 경험')
    .setChoiceValues(['없음', '1년 미만', '1~3년', '3년 이상']).setRequired(true);

  // 2. 행동 중요도 (영상 없이)
  form.addPageBreakItem().setTitle('행동 중요도')
    .setHelpText('아래 행동이 실제 면접 평가에 얼마나 영향을 준다고 보시나요?');
  ITEMS.forEach(function (item) {
    form.addScaleItem().setTitle(item[0] + ' — 면접 평가에 주는 영향').setBounds(1, 5)
      .setLabels('거의 없음', '매우 큼').setRequired(true);
  });
  form.addParagraphTextItem().setTitle('위 목록에 없지만 중요하게 보시는 비언어 행동이 있다면 적어 주세요(선택)');

  // 3. 영상별 평가
  const clips = CLIPS.filter(function (c) { return c.url; });
  if (clips.length === 0) {
    Logger.log('CLIPS 에 영상 링크가 없어 영상 평가 부분은 만들지 않았습니다.');
  }
  clips.forEach(function (clip, i) {
    form.addPageBreakItem().setTitle('영상 ' + (i + 1) + ' (' + clip.id + ')')
      .setHelpText('영상 링크: ' + clip.url + '\n영상을 끝까지 보신 뒤 평가해 주세요.');
    ITEMS.concat([OVERALL]).forEach(function (item) {
      form.addScaleItem().setTitle('[' + clip.id + '] ' + item[0]).setHelpText(criteriaText(item))
        .setBounds(1, 5).setLabels('나쁨', '좋음').setRequired(true);
    });
    form.addCheckboxItem().setTitle('[' + clip.id + '] 화면상 판단하기 어려운 항목(선택)')
      .setChoiceValues(ITEMS.map(function (item) { return item[0]; }));
    form.addParagraphTextItem().setTitle('[' + clip.id + '] 눈에 띈 장면과 시각(선택, 예: 0:42 머리 만짐)');
  });

  Logger.log('응답 링크(평가자께 보낼 것): ' + form.getPublishedUrl());
  Logger.log('편집 링크(팀만): ' + form.getEditUrl());
}
