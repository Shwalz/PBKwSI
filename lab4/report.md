# Laboratorium 4. Budowa i weryfikacja łańcuchów bloków

Środowisko: macOS, Apple Silicon (8 rdzeni), Java 17 (OpenJDK). Wykres: Python 3 i matplotlib.

## Uruchomienie

```bash
./run_lab.sh
```

Skrypt kompiluje `src/*.java` do `build/`, uruchamia kolejno `demo`, `zad1`, `zad2` i `zad3`, zapisuje wyniki w `logs/` i `results/`, a na końcu rysuje `wykres.png`. Pojedynczy tryb uruchamia polecenie `java -cp build Main zad2`.

## Pliki

| Plik | Zawartość |
|---|---|
| `src/Util.java` | SHA-256 w zapisie szesnastkowym, ciąg zer dla trudności, zapis tekstu w JSON |
| `src/Block.java` | blok: pola, konstruktory, `calculateHash`, `mineBlock`, `mineBlockParallel`, `toJson` |
| `src/Blockchain.java` | łańcuch: blok pierwotny, wydobycie kolejnego bloku, weryfikacja, JSON |
| `src/Node.java` | węzeł sieci z własną kopią łańcucha i mocą obliczeniową |
| `src/Network.java` | losowanie górnika według mocy, rozsyłanie bloków |
| `src/Main.java` | tryby `demo`, `zad1`, `zad2`, `zad3` |
| `wykres.py` | wykres średniego czasu wydobycia |
| `logs/*.log` | wyjście programu |
| `results/zad1.csv`, `results/zad1_proby.csv` | statystyki i wszystkie 180 pomiarów |

## Działanie aplikacji (tryb `demo`)

Aplikacja wydobywa bloki z trudnością 5, sprawdza łańcuch i wypisuje go w JSON (`logs/demo.log`):

```
Trudność: 5
Blok pierwotny: 00000c046a48c82f0724a4ce54f04075e31534ad3410c4238dd35e0db3b287b8
Wydobywanie bloku 1...
Blok został wydobyty: 00000ac5662a495934914ac05a2868b8f12a48fa62bfbd13acc374df02eb251a
Wydobywanie bloku 2...
Blok został wydobyty: 0000032ec29cad6855f54a5c959ef239c2d5dbf425ddffb7fe8a178c8f0c5ce7
Wydobywanie bloku 3...
Blok został wydobyty: 000009d34be0421470ffd5452b84aa3f9f3895a2c63c178112c8dc02ca656eb2

Łańcuch poprawny: true

Łańcuch bloków:
[
  {
    "hash": "00000c046a48c82f0724a4ce54f04075e31534ad3410c4238dd35e0db3b287b8",
    "previousHash": "0",
    "data": "Blok pierwotny",
    "timeStamp": 0,
    "nonce": 504916
  },
  {
    "hash": "00000ac5662a495934914ac05a2868b8f12a48fa62bfbd13acc374df02eb251a",
    "previousHash": "00000c046a48c82f0724a4ce54f04075e31534ad3410c4238dd35e0db3b287b8",
    "data": "Alice -> Bob: 5",
    ...
```

## Zadanie 1. Utworzenie bloku

### Klasa `Block`

Pola odpowiadają strukturze z instrukcji:

```java
public class Block {
    public String hash;
    public String previousHash;
    private String data;
    private final long timeStamp;
    private int nonce;
```

Konstruktor zapisuje dane, hash poprzedniego bloku i znacznik czasu, a potem liczy pierwszy hash przy `nonce = 0`:

```java
public Block(String data, String previousHash) {
    this(data, previousHash, System.currentTimeMillis());
}

public Block(String data, String previousHash, long timeStamp) {
    this.data = data;
    this.previousHash = previousHash;
    this.timeStamp = timeStamp;
    this.hash = calculateHash();
}
```

Trzeci konstruktor, `Block(Block other)`, kopiuje blok. Węzły w zadaniu 3 dostają kopie, więc zmiana bloku w jednym węźle nie zmienia go w pozostałych.

### Hash bloku

Hash obejmuje wszystkie pola bloku poza samym hashem: `previousHash`, `timeStamp`, `nonce` i `data`. Zmiana dowolnego z nich daje inny hash.

```java
public String calculateHash() {
    return calculateHash(nonce);
}

private String calculateHash(int candidate) {
    return Util.sha256(previousHash + timeStamp + candidate + data);
}
```

`Util.sha256` używa `MessageDigest.getInstance("SHA-256")` i zamienia 32 bajty skrótu na 64 znaki szesnastkowe. Obiekt `MessageDigest` jest w `ThreadLocal`, bo nie jest bezpieczny wątkowo, a korzysta z niego wydobywanie wielowątkowe.

### Wydobycie bloku (Proof-of-Work)

```java
public void mineBlock(int difficulty) {
    String target = Util.zeros(difficulty);
    while (!hash.substring(0, difficulty).equals(target)) {
        nonce++;
        hash = calculateHash();
    }
}
```

`Util.zeros(d)` zwraca napis z `d` zer. Pętla zwiększa `nonce` i przelicza hash, aż hash zacznie się od `d` zer. Nie da się przewidzieć, który `nonce` da taki hash, więc jedyną metodą jest przeszukiwanie kolejnych wartości.

### Wydobycie wielowątkowe

```java
long range = (long) Integer.MAX_VALUE / threads;
for (int t = 0; t < threads; t++) {
    int from = (int) (t * range);
    int to = (int) Math.min(Integer.MAX_VALUE, from + range);
    workers[t] = new Thread(() -> {
        for (int n = from; n < to && !found.get(); n++) {
            String h = calculateHash(n);
            if (h.startsWith(target) && found.compareAndSet(false, true)) {
                result[0] = n;
                resultHash[0] = h;
            }
        }
    });
```

Zakres `int` jest podzielony na tyle rozłącznych przedziałów, ile jest wątków. Każdy wątek sprawdza swój przedział. `AtomicBoolean found` zatrzymuje wszystkie wątki po pierwszym trafieniu, a `compareAndSet` gwarantuje, że wynik zapisze tylko jeden wątek. Po `join()` blok dostaje znaleziony `nonce` i hash.

### Łańcuch i wydobywanie kolejnych bloków

`Blockchain` przechowuje bloki w `ArrayList<Block>`. Konstruktor wydobywa blok pierwotny z `previousHash = "0"`:

```java
public Blockchain(int difficulty) {
    this.difficulty = difficulty;
    Block genesis = new Block("Blok pierwotny", GENESIS_PREVIOUS_HASH, 0L);
    genesis.mineBlock(difficulty);
    chain.add(genesis);
}

public Block mineNext(String data) {
    Block block = new Block(data, last().hash);
    block.mineBlock(difficulty);
    chain.add(block);
    return block;
}
```

Każdy nowy blok dostaje hash ostatniego bloku łańcucha jako `previousHash`. Na tym polega powiązanie bloków.

### Pomiar czasu wydobycia

`Main.zad1()` dla każdej trudności od 1 do 6 wydobywa 20 nowych bloków i mierzy czas `System.nanoTime()`. `Main.stats()` liczy średnią, minimum, maksimum i odchylenie standardowe z próby (dzielnik n−1). Każdy blok ma inne dane, więc każda próba to niezależne wyszukiwanie.

Wyniki (`logs/zad1.log`, `results/zad1.csv`):

**Jeden wątek, 20 prób na poziom**

| Trudność | Średnia [ms] | Min [ms] | Max [ms] | Odch. std [ms] | Średnie nonce |
|---|---|---|---|---|---|
| 1 | 0,184 | 0,000 | 0,432 | 0,132 | 9 |
| 2 | 0,685 | 0,001 | 2,599 | 0,743 | 217 |
| 3 | 3,046 | 0,082 | 12,719 | 3,487 | 3 702 |
| 4 | 45,639 | 4,346 | 198,490 | 44,811 | 72 676 |
| 5 | 735,359 | 30,524 | 2 217,320 | 675,978 | 1 178 159 |
| 6 | 12 146,785 | 287,114 | 73 640,789 | 15 993,196 | 19 664 307 |

**8 wątków, 20 prób na poziom**

| Trudność | Średnia [ms] | Min [ms] | Max [ms] | Odch. std [ms] | Przyspieszenie |
|---|---|---|---|---|---|
| 4 | 11,663 | 1,199 | 86,639 | 18,633 | 3,9× |
| 5 | 86,644 | 0,273 | 409,037 | 95,015 | 8,5× |
| 6 | 2 240,026 | 37,319 | 10 474,197 | 2 354,076 | 5,4× |

W jednym wątku `nonce` startuje od 0 i rośnie o 1, więc równa się liczbie sprawdzonych hashy. W trybie wielowątkowym `nonce` zależy od początku przedziału wątku, dlatego go nie podaję. Przyspieszenie przy trudności 5 przekracza liczbę wątków, bo przy 20 próbach wynik zależy od szczęścia: inny wątek może trafić na pasujący hash wcześniej w swoim przedziale.

![Średni czas wydobycia](wykres.png)

**Wzrost czasu jest wykładniczy.** Hash jest losowym ciągiem szesnastkowym, a każda cyfra jest zerem z prawdopodobieństwem 1/16. Hash z `d` zerami na początku wypada średnio raz na 16^d prób:

| Trudność | Oczekiwana liczba hashy 16^d | Zmierzone średnie nonce | Iloraz kolejnych średnich czasów |
|---|---|---|---|
| 1 | 16 | 9 | – |
| 2 | 256 | 217 | 3,7 |
| 3 | 4 096 | 3 702 | 4,4 |
| 4 | 65 536 | 72 676 | 15,0 |
| 5 | 1 048 576 | 1 178 159 | 16,1 |
| 6 | 16 777 216 | 19 664 307 | 16,5 |

Dla trudności 4–6 każdy poziom wydłuża wydobycie około 16 razy. Na wykresie w skali logarytmicznej punkty leżą na prostej. Dla trudności 1–3 iloraz jest mniejszy, bo czas jednej próby jest porównywalny ze stałym narzutem pomiaru i rozgrzewania JVM.

Pojedyncze wyniki są losowe: liczba prób do sukcesu ma rozkład geometryczny, w którym odchylenie standardowe jest bliskie średniej. Dlatego przy trudności 6 czasy wahają się od 0,3 s do 73,6 s. Losowy jest pojedynczy pomiar, a średnia rośnie wykładniczo.

## Zadanie 2. Weryfikacja bloku

### Metoda weryfikacji

`Blockchain.validBlock()` sprawdza jeden blok, a `Blockchain.verify()` cały łańcuch:

```java
public static List<String> validBlock(Block block, Block previous, int difficulty) {
    List<String> errors = new ArrayList<>();
    if (!block.hash.equals(block.calculateHash())) {
        errors.add("niepoprawny hash");
    }
    if (!block.hash.startsWith(Util.zeros(difficulty))) {
        errors.add("hash nie spełnia trudności " + difficulty);
    }
    String expectedPrevious = previous == null ? GENESIS_PREVIOUS_HASH : previous.hash;
    if (!block.previousHash.equals(expectedPrevious)) {
        errors.add("previousHash nie zgadza się z poprzednim blokiem");
    }
    return errors;
}

public static List<String> verify(List<Block> blocks, int difficulty) {
    List<String> report = new ArrayList<>();
    for (int i = 0; i < blocks.size(); i++) {
        Block previous = i == 0 ? null : blocks.get(i - 1);
        for (String e : validBlock(blocks.get(i), previous, difficulty)) {
            report.add("blok " + i + ": " + e);
        }
    }
    return report;
}
```

1. **Poprawność hasha:** zapisany hash musi być równy hashowi przeliczonemu z bieżących pól bloku. Każda zmiana danych, `nonce`, znacznika czasu lub `previousHash` bez ponownego wydobycia daje błąd.
2. **Warunek trudności:** hash musi zaczynać się od `difficulty` zer.
3. **Zgodność `previousHash`:** blok musi wskazywać hash bloku przed nim, a blok pierwotny wartość `"0"`.

`verify()` zwraca listę wszystkich błędów, a nie tylko pierwszy, więc widać, które bloki są uszkodzone. `isChainValid()` zwraca `true`, gdy lista jest pusta.

### Modyfikacja łańcucha (`Main.zad2()`, `logs/zad2.log`)

Program wydobywa 5 bloków z trudnością 4, a potem kolejno:

```
1. Łańcuch po wydobyciu pięciu bloków (trudność 4)
  0  nonce=26891    hash=000087d5acdb5187...  prev=0...  dane=Blok pierwotny
  1  nonce=34162    hash=0000689acc9b54a0...  prev=000087d5acdb5187...  dane=Alice -> Bob: 10
  2  nonce=53597    hash=00006868a6ae0e1a...  prev=0000689acc9b54a0...  dane=Bob -> Carol: 4
  3  nonce=46171    hash=00001d25d96a16b6...  prev=00006868a6ae0e1a...  dane=Carol -> Dave: 3
  4  nonce=23007    hash=00000873a613dd02...  prev=00001d25d96a16b6...  dane=Dave -> Alice: 1
Weryfikacja: łańcuch poprawny

2. Zmiana danych w bloku 1: "Alice -> Bob: 10" -> "Alice -> Bob: 1000"
Weryfikacja: łańcuch NIEPOPRAWNY
  blok 1: niepoprawny hash

3. Ponowne wydobycie zmienionego bloku 1
  1  nonce=329055   hash=000051c289407c6a...  prev=000087d5acdb5187...  dane=Alice -> Bob: 1000
  2  nonce=53597    hash=00006868a6ae0e1a...  prev=0000689acc9b54a0...  dane=Bob -> Carol: 4
Weryfikacja: łańcuch NIEPOPRAWNY
  blok 2: previousHash nie zgadza się z poprzednim blokiem

4. Przebudowa bloków 2-4
  0  nonce=26891    hash=000087d5acdb5187...  prev=0...  dane=Blok pierwotny
  1  nonce=329055   hash=000051c289407c6a...  prev=000087d5acdb5187...  dane=Alice -> Bob: 1000
  2  nonce=26383    hash=00004fbc6840f47b...  prev=000051c289407c6a...  dane=Bob -> Carol: 4
  3  nonce=16678    hash=000010029f8f73b6...  prev=00004fbc6840f47b...  dane=Carol -> Dave: 3
  4  nonce=17142    hash=000046c5d36f4948...  prev=000010029f8f73b6...  dane=Dave -> Alice: 1
Weryfikacja: łańcuch poprawny
Czas przebudowy trzech bloków: 42.0 ms

5. Zmiana nonce w bloku 3 i previousHash w bloku 4
Weryfikacja: łańcuch NIEPOPRAWNY
  blok 3: niepoprawny hash
  blok 4: niepoprawny hash
  blok 4: previousHash nie zgadza się z poprzednim blokiem
```

- **Krok 2.** Zmiana danych w bloku 1 psuje jego hash. Zapisany hash nadal zaczyna się od zer, ale nie odpowiada już zawartości bloku.
- **Krok 3.** Po ponownym wydobyciu blok 1 jest poprawny, ale ma nowy hash (`000051c2...`). Blok 2 nadal wskazuje stary hash (`0000689a...`), więc łańcuch jest zerwany między blokami 1 i 2. Bloki 2–4 same w sobie pozostają poprawne, tylko nie łączą się z nowym blokiem 1.
- **Krok 4.** Dopiero ponowne wydobycie wszystkich bloków od 2 do 4, z aktualizacją `previousHash`, przywraca poprawny łańcuch.
- **Krok 5.** Zmiana `nonce` psuje hash bloku 3. Zmiana `previousHash` w bloku 4 psuje i jego hash, i powiązanie z blokiem 3.

### Dlaczego zmiana jednego bloku wymaga przebudowy całego łańcucha?

Hash bloku obejmuje `previousHash`. Zmiana bloku `i` zmienia jego hash, więc blok `i+1` musi dostać nowy `previousHash`. Wtedy zmienia się też jego hash, co z kolei wymaga zmiany bloku `i+2`, i tak dalej do końca łańcucha. Każdy z tych bloków trzeba wydobyć od nowa, a każde wydobycie kosztuje średnio 16^d hashy. Fałszerz musi więc powtórzyć całą pracę wykonaną od zmienionego bloku i jednocześnie wyprzedzić sieć, która w tym czasie dokłada nowe bloki. To jest podstawa niezmienności łańcucha.

## Zadanie 3. Symulacja sieci blockchain

### Klasy `Node` i `Network`

Każdy węzeł ma nazwę, moc obliczeniową (udział w mocy sieci) i własną kopię łańcucha:

```java
public Node(String name, double power, Blockchain genesis) {
    this.name = name;
    this.power = power;
    this.blockchain = new Blockchain(genesis);
}

public boolean receiveBlock(Block block) {
    return blockchain.append(block);
}
```

`Blockchain.append()` dodaje blok tylko wtedy, gdy `validBlock()` nie zwraca błędów względem ostatniego bloku węzła:

```java
public boolean append(Block block) {
    if (!validBlock(block, last(), difficulty).isEmpty()) {
        return false;
    }
    chain.add(new Block(block));
    return true;
}
```

`Network.drawMiner()` losuje górnika z prawdopodobieństwem proporcjonalnym do jego mocy. Odpowiada to wyścigowi w Proof-of-Work: węzeł z 40% mocy sieci liczy 40% wszystkich hashy, więc jako pierwszy znajduje średnio 40% bloków. `Network.broadcast()` wysyła kopię bloku do pozostałych węzłów i zapisuje, czy każdy węzeł go przyjął.

```java
public Node drawMiner(List<Node> candidates) {
    double total = candidates.stream().mapToDouble(Node::getPower).sum();
    double r = random.nextDouble() * total;
    for (Node n : candidates) {
        r -= n.getPower();
        if (r < 0) {
            return n;
        }
    }
    return candidates.get(candidates.size() - 1);
}
```

### Rozsyłanie i weryfikacja bloków (`Main.networkDemo()`)

Trzy węzły (A 40%, B 35%, C 25%), trudność 4, 12 rund. W każdej rundzie wylosowany górnik naprawdę wydobywa blok, a pozostałe węzły go weryfikują:

```
Symulacja sieci: 3 węzły, trudność 4
Runda  1: Górnik B wydobył blok 0000cd45711de050...
  Górnik A: zweryfikowany, dodany
  Górnik C: zweryfikowany, dodany
...
Górnik A: wydobyte bloki: 4, długość łańcucha: 13, łańcuch poprawny: true, ostatni hash: 000010cd292daa24...
Górnik B: wydobyte bloki: 5, długość łańcucha: 13, łańcuch poprawny: true, ostatni hash: 000010cd292daa24...
Górnik C: wydobyte bloki: 3, długość łańcucha: 13, łańcuch poprawny: true, ostatni hash: 000010cd292daa24...

Górnik C rozsyła sfałszowany blok (dane zmienione po wydobyciu):
  Górnik A: odrzucony
  Górnik B: odrzucony
Górnik C rozsyła blok bez wymaganej trudności:
  Górnik A: odrzucony
  Górnik B: odrzucony
```

Wszystkie węzły mają ten sam łańcuch o tym samym ostatnim hashu. Blok zmieniony po wydobyciu i blok bez wymaganej trudności są odrzucane.

### Atak 51%

Atakujący A wysyła płatność do sklepu, a równolegle w ukryciu wydobywa własną gałąź z transakcją, która przelewa te same środki na jego drugi portfel. Gdy sklep uzna płatność za potwierdzoną i wyda towar, A publikuje swoją gałąź. Jeśli jest dłuższa, węzły przechodzą na nią zgodnie z regułą najdłuższego łańcucha i płatność dla sklepu znika.

Regułę najdłuższego łańcucha realizuje `Node.receiveChain()`:

```java
public boolean receiveChain(List<Block> candidate) {
    if (candidate.size() <= blockchain.size()) {
        return false;
    }
    if (!Blockchain.verify(candidate, blockchain.getDifficulty()).isEmpty()) {
        return false;
    }
    if (!candidate.get(0).hash.equals(blockchain.getBlocks().get(0).hash)) {
        return false;
    }
    blockchain.replaceWith(candidate);
    return true;
}
```

Węzeł przyjmuje cudzy łańcuch tylko wtedy, gdy jest dłuższy, w pełni poprawny i ma ten sam blok pierwotny. Atakujący nie może więc podrobić bloków. Może tylko wydobyć więcej poprawnych bloków niż reszta sieci.

**Wyścig atakującego z siecią.** `Main.race()` modeluje go blok po bloku: każdy kolejny blok z prawdopodobieństwem `q` znajduje atakujący, a z prawdopodobieństwem `1−q` sieć uczciwa. Atak się udaje, gdy płatność ma co najmniej `z` potwierdzeń, a gałąź atakującego jest dłuższa.

`Main.exact()` liczy to samo prawdopodobieństwo analitycznie. Zanim sieć uczciwa wydobędzie `z` bloków, atakujący wydobywa `k` bloków z rozkładem ujemnym dwumianowym. Szansa odrobienia straty `z−k+1` bloków wynosi `(q/p)^(z−k+1)` (problem ruiny gracza):

```java
for (int k = 0; k < 5000; k++) {
    if (k > 0) {
        logTerm += Math.log(q) + Math.log((double) (k + z - 1) / k);
    }
    double reach = k > z ? 1.0 : Math.pow(q / p, z - k + 1);
    result += Math.exp(logTerm) * reach;
}
```

Dla `q ≥ 0,5` funkcja zwraca 1. Symulacja Monte Carlo (100 000 prób) zgadza się ze wzorem z dokładnością do kilku dziesiątych punktu procentowego:

| Scenariusz | z = 1 | z = 3 | z = 6 |
|---|---|---|---|
| Faza 1: A = 40% vs B+C = 60% | 58,34% (wzór 58,67%) | 48,31% (48,30%) | 38,17% (38,14%) |
| Faza 2: A = 55% vs B+C = 45% | 100% | 100% | 100% |
| B = 35% vs reszta | 43,20% (43,35%) | 30,55% (30,75%) | 19,93% (19,92%) |
| C = 25% vs reszta | 20,82% (20,83%) | 9,33% (9,41%) | 3,23% (3,24%) |
| C = 20% vs reszta | 13,05% (13,00%) | 4,07% (4,17%) | 0,88% (0,88%) |

Wzór Nakamoto z dokumentu o Bitcoinie daje wyższe wartości, bo za sukces uznaje już dogonienie sieci (remis), a postęp atakującego przybliża rozkładem Poissona. Tutaj atakujący musi sieć wyprzedzić.

**Podwójne wydawanie na prawdziwych blokach.** `Main.doubleSpend()` wydobywa bloki z trudnością 3, a sklep czeka na 3 potwierdzenia. Atakujący z mniejszością mocy rezygnuje, gdy traci 6 bloków. Przebieg fazy 2 (`logs/zad3.log`):

```
Podwójne wydawanie, Faza 2: A=55%, B=25%, C=20%, sklep czeka na 3 potwierdzenia
Sieć uczciwa: blok 3 z transakcją "A -> Sklep: 10 BTC"
Górnik A: prywatny blok 3 z transakcją "A -> A (drugi portfel): 10 BTC"
Runda  1: Górnik A | długość łańcucha publicznego:  4, prywatnego A:  5 | potwierdzenia płatności: 1
Runda  2: Górnik C | długość łańcucha publicznego:  5, prywatnego A:  5 | potwierdzenia płatności: 2
Runda  3: Górnik C | długość łańcucha publicznego:  6, prywatnego A:  5 | potwierdzenia płatności: 3
...
Runda 38: Górnik A | długość łańcucha publicznego: 23, prywatnego A: 23 | potwierdzenia płatności: 20
Runda 39: Górnik A | długość łańcucha publicznego: 23, prywatnego A: 24 | potwierdzenia płatności: 20
A publikuje dłuższy łańcuch prywatny:
  Górnik B: łańcuch zweryfikowany i przyjęty (reguła najdłuższego łańcucha)
  Górnik C: łańcuch zweryfikowany i przyjęty (reguła najdłuższego łańcucha)
Transakcja "A -> Sklep: 10 BTC" w łańcuchu sieci: NIE MA (towar wydany, zapłata cofnięta)
```

Od rundy 2 do 38 łańcuch uczciwy był dłuższy lub równy prywatnemu, a płatność miała już 20 potwierdzeń. Atakujący z przewagą mocy i tak dogonił sieć i cofnął płatność. W pokazanym przebiegu fazy 1 (A = 40%) atak też się udał, bo A szybko wydobył dwa bloki z rzędu. Dlatego wynik ocenia seria 200 ataków na prawdziwych blokach:

| Faza | Udane ataki |
|---|---|
| A = 40% | 99/200 (49,5%) |
| A = 55% | 200/200 (100%) |

### Kiedy możliwy jest atak 51%?

Atak jest pewny, gdy atakujący ma więcej niż połowę mocy obliczeniowej sieci. Wtedy w dłuższym okresie wydobywa bloki szybciej niż wszyscy pozostali razem, więc jego gałąź prędzej czy później będzie najdłuższa, niezależnie od liczby potwierdzeń (faza 2: 100%).

W fazie 1 górnik A ma 40%, czyli najwięcej spośród trzech górników, ale mniej niż B i C razem (60%). Atak jest wtedy tylko loterią: jego szansa maleje wykładniczo z liczbą potwierdzeń (58% przy 1, 48% przy 3, 38% przy 6). Przy 40% mocy spada jednak wolno, więc taki górnik też jest groźny. Liczy się udział w mocy całej sieci, a nie bycie największym górnikiem.

### Jakie zagrożenia powoduje?

- **Podwójne wydawanie:** cofnięcie potwierdzonej płatności po otrzymaniu towaru, co pokazuje symulacja.
- **Cenzura:** atakujący może pomijać wybrane transakcje i odrzucać bloki innych górników.
- **Przejęcie nagród:** bloki uczciwych górników trafiają do porzuconej gałęzi, więc tracą oni nagrody.
- **Utrata zaufania:** potwierdzenia przestają cokolwiek gwarantować, co obniża wartość całej sieci.

Atakujący nie może wydać cudzych środków ani zmienić cudzych transakcji. W prawdziwym blockchainie wymagałoby to kluczy prywatnych właścicieli, a niepoprawny blok i tak odrzuci każdy węzeł, bo `receiveChain()` sprawdza cały łańcuch.

### Dlaczego duże sieci są na niego odporne?

- **Koszt:** potrzeba więcej sprzętu i energii niż ma cała reszta sieci. W dużej sieci są to ogromne nakłady, a moc rozkłada się na wielu niezależnych górników.
- **Rachunek ekonomiczny:** udany atak obniża wartość waluty, w którą atakujący zainwestował. Uczciwe kopanie przynosi pewniejszy zysk.
- **Potwierdzenia:** atakujący z mniejszością mocy ma szansę malejącą wykładniczo z liczbą potwierdzeń, więc odbiorca może dobrać `z` do wartości transakcji.
- **Wykrywalność:** koncentracja mocy w jednej puli jest widoczna publicznie i górnicy mogą przenieść się do innych pul.

## Odstępstwa od instrukcji

- Nazwy klas i pól są w wersji angielskiej z treści zadań (`Block`, `previousHash`, `Node`, `Blockchain`), a komunikaty programu po polsku.
- W sieci losowanie górnika według mocy zastępuje równoległe wydobywanie przez wszystkie węzły, ale zwycięzca wydobywa blok naprawdę, z pełnym Proof-of-Work.
