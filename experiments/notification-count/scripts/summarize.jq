# 여러 번의 출력을 하나로 모음. 시간(ms)은 회차 순서의 배열
def same_in_all: unique | if length == 1 then .[0] else error("회차마다 다른 값: \(.)") end;
def merged: if (.[0] | type) == "object" then . as $all | .[0] | with_entries(.key as $k | .value = ($all | map(.[$k]) | if ($k == "p50" or $k == "p95" or $k == "indexBytes") then . else merged end)) else same_in_all end;
if length != 3 then error("세 번의 출력이 있어야 함: \(length)") else { runs: length } + merged end
