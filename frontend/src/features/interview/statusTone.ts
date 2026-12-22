// 장치 점검·녹화 중 상태 표시의 색 묶음. 색만으로 뜻을 전하지 않도록 StatusPill이 아이콘과 문장을 함께 보인다.
// good: 그대로 두면 됨, fix: 조금 고치면 됨, bad: 지금은 안 됨, wait: 아직 판단 전
export type StatusTone = 'good' | 'fix' | 'bad' | 'wait'
