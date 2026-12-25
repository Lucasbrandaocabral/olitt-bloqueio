# Leva a porta 53 (que o Android não libera para apps) até o Olitt Bloqueio.
# IP, PORTA e LIGAR são definidos pelo app antes deste texto.
T="iptables -w -t nat"
for c in PREROUTING OUTPUT; do while $T -D $c -j OLITT 2>/dev/null; do :; done; done
$T -F OLITT 2>/dev/null
$T -X OLITT 2>/dev/null
[ "$LIGAR" = 1 ] || exit 0
$T -N OLITT || exit 1
for p in udp tcp; do $T -A OLITT -p $p -d $IP --dport 53 -j DNAT --to-destination $IP:$PORTA || exit 1; done
for c in PREROUTING OUTPUT; do $T -I $c -j OLITT || exit 1; done
echo PRONTO
