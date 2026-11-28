#!/bin/zsh
# 가상 스레드 vs 고정 풀 10 vs 설교마다 일반 스레드. JDK 21·24, 동시 설교 1·3·10·100편, 설정마다 새 JVM, 워밍업 1회 + 측정 5회.
set -e
cd "$(dirname "$0")"
PORT=18765
python3 -I stub.py $PORT & STUB=$!
trap "kill $STUB" EXIT
sleep 1
OUT=results.tsv
echo "jdk\texecutor\tsermons\trun\twall_ms\tpeak_threads\tpeak_pool_threads\tpeak_reaper_threads\tfailures" > $OUT
for JH in $HOME/Library/Java/JavaVirtualMachines/azul-21.0.12.1/Contents/Home /usr; do
  for N in 1 3 10 100; do
    for EX in virtual fixed10 platform; do
      $JH/bin/java Bench.java $EX $N 5 $PORT >> $OUT
    done
  done
done
echo done
