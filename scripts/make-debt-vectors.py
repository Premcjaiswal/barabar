"""Writes debt-vectors.json. An independent third implementation of the arithmetic, so the
expected values are not produced by either of the two implementations under test."""
import heapq, io, itertools, json, sys

def split(amount, kind, parts):
    parts = sorted(parts, key=lambda p: p[0])
    if kind == 'EQUAL':
        n = len(parts); base, extra = divmod(amount, n)
        return {m: base + (1 if i < extra else 0) for i, (m, _) in enumerate(parts)}
    if kind == 'SHARES':
        total = sum(v for _, v in parts)
        floors = {m: amount * v // total for m, v in parts}
        rema = {m: amount * v % total for m, v in parts}
        left = amount - sum(floors.values())
        for m in sorted(rema, key=lambda m: (-rema[m], m))[:left]:
            floors[m] += 1
        return {m: s for m, s in floors.items() if s}
    if kind == 'EXACT':
        assert sum(v for _, v in parts) == amount
        return {m: v for m, v in parts if v}
    raise ValueError(kind)

def net_of(expenses, settlements):
    net = {}
    for e in expenses:
        net[e['paidByMemberId']] = net.get(e['paidByMemberId'], 0) + e['amountMinor']
        shares = split(e['amountMinor'], e['splitType'], [(p['memberId'], p['value']) for p in e['participants']])
        assert sum(shares.values()) == e['amountMinor']
        for m, s in shares.items():
            net[m] = net.get(m, 0) - s
    for s in settlements:
        net[s['fromMemberId']] = net.get(s['fromMemberId'], 0) + s['amountMinor']
        net[s['toMemberId']] = net.get(s['toMemberId'], 0) - s['amountMinor']
    assert sum(net.values()) == 0
    return {m: v for m, v in net.items() if v}

def simplify(net):
    cred = [(-v, m) for m, v in net.items() if v > 0]
    debt = [(v, m) for m, v in net.items() if v < 0]   # v negative: most negative first
    heapq.heapify(cred); heapq.heapify(debt)
    out = []
    while cred and debt:
        c, cm = heapq.heappop(cred); d, dm = heapq.heappop(debt)
        c, d = -c, -d
        pay = min(c, d)
        out.append({'fromMemberId': dm, 'toMemberId': cm, 'amountMinor': pay})
        if c > pay: heapq.heappush(cred, (-(c - pay), cm))
        if d > pay: heapq.heappush(debt, (-(d - pay), dm))
    return out

def everyone(ids, value=None):
    return [{'memberId': i, 'value': value} for i in ids]

def exp(desc, payer, amount, kind, parts):
    return {'description': desc, 'paidByMemberId': payer, 'amountMinor': amount, 'splitType': kind, 'participants': parts}

def pay(f, t, amount):
    return {'fromMemberId': f, 'toMemberId': t, 'amountMinor': amount}

# The landing page's example: Asha 1, Rohit 2, Meera 3, Kabir 4.
VILLA_EQUAL = exp('Villa for two nights', 1, 1200000, 'EQUAL', everyone([1, 2, 3, 4]))
VILLA_SHARES = exp('Villa for two nights', 1, 1200000, 'SHARES',
                   [{'memberId': 1, 'value': 150}, {'memberId': 2, 'value': 150}, {'memberId': 3, 'value': 100}, {'memberId': 4, 'value': 100}])
DINNER = exp('Dinner at the shack', 2, 400000, 'EQUAL', everyone([1, 2, 3]))
SCOOTERS = exp('Train tickets', 3, 640000, 'EQUAL', everyone([1, 2, 3, 4]))

ledgers = []
def add(name, expenses, settlements=()):
    ledgers.append({'name': name, 'members': 4, 'expenses': list(expenses), 'settlements': list(settlements)})

for villa_mode in ('equal', 'shares'):
    for on in itertools.product([True, False], repeat=3):
        chosen = []
        names = []
        if on[0]: chosen.append(VILLA_EQUAL if villa_mode == 'equal' else VILLA_SHARES); names.append('villa ' + ('split equally' if villa_mode == 'equal' else 'by shares'))
        if on[1]: chosen.append(DINNER); names.append('dinner')
        if on[2]: chosen.append(SCOOTERS); names.append('train tickets')
        if not on[0] and villa_mode == 'shares':
            continue  # the same ledger as the equal case without the villa
        add('demo: ' + (', '.join(names) if names else 'nothing added'), chosen)

add('one paisa cannot be shared three ways: the payer is left owed 67 and 66 paise',
    [exp('Tea', 1, 100, 'EQUAL', everyone([1, 2, 3]))])
add('someone pays for others and takes no share themself',
    [exp('Tickets', 4, 90000, 'EQUAL', everyone([1, 2, 3]))])
add('an exact split, with a participant at nothing dropped',
    [exp('Groceries', 2, 123456, 'EXACT', [{'memberId': 1, 'value': 100000}, {'memberId': 2, 'value': 23456}, {'memberId': 3, 'value': 0}])])
add('a payment reduces what is owed',
    [exp('Cab', 1, 120000, 'EQUAL', everyone([1, 2, 3, 4]))], [pay(2, 1, 30000), pay(3, 1, 10000)])
add('paying back in full leaves everyone square',
    [exp('Cab', 1, 90000, 'EQUAL', everyone([1, 2, 3]))], [pay(2, 1, 30000), pay(3, 1, 30000)])
add('paying too much turns the debt round',
    [exp('Cab', 1, 60000, 'EQUAL', everyone([1, 2]))], [pay(2, 1, 50000)])
add('equal amounts owed: the lower member id is matched first',
    [exp('Lunch', 1, 40000, 'EQUAL', everyone([3, 4])), exp('Coffee', 2, 40000, 'EQUAL', everyone([3, 4]))])
add('the worked example from the architecture document',
    [exp('a', 1, 500000, 'EXACT', [{'memberId': 3, 'value': 350000}, {'memberId': 4, 'value': 150000}]),
     exp('b', 2, 100000, 'EXACT', [{'memberId': 4, 'value': 100000}])])
add('debts that cancel through a third person need fewer payments',
    [exp('a', 1, 30000, 'EXACT', [{'memberId': 2, 'value': 30000}]),
     exp('b', 2, 30000, 'EXACT', [{'memberId': 3, 'value': 30000}])])
add('a circle of debts cancels to nothing',
    [exp('a', 1, 30000, 'EXACT', [{'memberId': 2, 'value': 30000}]),
     exp('b', 2, 30000, 'EXACT', [{'memberId': 3, 'value': 30000}]),
     exp('c', 3, 30000, 'EXACT', [{'memberId': 1, 'value': 30000}])])

for ledger in ledgers:
    net = net_of(ledger['expenses'], ledger['settlements'])
    ledger['expectedNet'] = [{'memberId': m, 'netMinor': net[m]} for m in sorted(net)]
    ledger['expectedPayments'] = simplify(net)
    back = {}
    for p in ledger['expectedPayments']:
        back[p['toMemberId']] = back.get(p['toMemberId'], 0) + p['amountMinor']
        back[p['fromMemberId']] = back.get(p['fromMemberId'], 0) - p['amountMinor']
    assert back == net, ledger['name']
    assert len(ledger['expectedPayments']) <= max(0, len(net) - 1)

doc = {
    'about': "Shared test vectors for balances and for 'who pays whom' with debts simplified. The backend "
             "(the real API, against MySQL) and the landing page's TypeScript port must both produce exactly "
             "these results. Amounts are paise. Members are numbered 1 to 'members' in the order they joined. "
             "'expectedNet' lists only members who are not square: positive is owed money, negative owes. "
             "'expectedPayments' is in the order the payments are produced. The ledgers named 'demo: ...' are "
             "every state the example on the landing page can be in.",
    'ledgers': ledgers,
}
io.open(sys.argv[1], 'w', encoding='utf-8', newline='\n').write(json.dumps(doc, indent=2, ensure_ascii=False) + '\n')
print(len(ledgers), 'ledgers')
for l in ledgers[:3]:
    print(l['name'], l['expectedNet'], l['expectedPayments'])
