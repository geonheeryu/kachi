# 여러 번의 값을 하나로 모으는 함수. 시간(ms)은 회차 순서의 배열
def same_in_all: unique | if length == 1 then .[0] else error("회차마다 다른 값: \(.)") end;
def merged: {
  rows: map(.rows) | same_in_all,
  keys: map(.keys) | same_in_all,
  docs: map(.docs) | same_in_all,
  sorted: map(.sorted) | same_in_all,
  scans: map([.plan | scan("\\{[^}]*\\}")] | unique) | same_in_all,
  p50: map(.p50),
  p95: map(.p95)
};
