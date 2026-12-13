import com.ibm.icu.lang.UCharacter;
import com.ibm.icu.text.Normalizer2;
import com.ibm.icu.text.Transliterator;
import com.ibm.icu.util.VersionInfo;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

// Run with java --class-path <icu4j.jar> GenerateTextTables.java from this crate.
// Data source and license: https://github.com/unicode-org/icu/blob/main/LICENSE
class GenerateTextTables {
    private static final Normalizer2 NFC = Normalizer2.getNFCInstance();
    private static final Normalizer2 NFD = Normalizer2.getNFDInstance();
    private static final Normalizer2 NFKD = Normalizer2.getNFKDInstance();

    public static void main(String[] args) throws IOException {
        System.out.println("Generating text tables with ICU " + VersionInfo.ICU_VERSION + ", Unicode " + UCharacter.getUnicodeVersion());
        generatePinyin();
        generateNormalization();
    }

    private static void generatePinyin() throws IOException {
        Transliterator hanLatin = Transliterator.getInstance("Han-Latin");
        var indices = new LinkedHashMap<String, Integer>();
        int covered = 0;
        try (var out = output("pinyin.bin")) {
            for (int code = 0x4e00; code <= 0x9fff; code++) {
                String pronunciation = NFD.normalize(hanLatin.transliterate(Character.toString(code)));
                String syllable = pronunciation.replace("u\u0308", "v").replaceAll("[^a-z]", "");
                int index = syllable.isEmpty() ? 0 : indices.computeIfAbsent(syllable, key -> indices.size() + 1);
                if (index > 0) covered++;
                out.writeShort(Short.reverseBytes((short) index));
            }
            out.write(String.join("\n", indices.keySet()).getBytes(StandardCharsets.US_ASCII));
        }
        if (covered < 3500) throw new IllegalStateException("Han-Latin data is incomplete");
        System.out.println("Han-Latin coverage: " + covered);
    }

    private static void generateNormalization() throws IOException {
        var expansions = new TreeMap<Integer, Integer>();
        var folds = new TreeMap<Integer, Integer>();
        var text = new ByteArrayOutputStream();
        var classes = new TreeMap<Integer, Integer>();
        var composition = new TreeMap<Long, Integer>();
        for (int code = 0; code <= Character.MAX_CODE_POINT; code++) {
            if (code >= 0xd800 && code <= 0xdfff) continue;
            String scalar = Character.toString(code);
            addMapping(expansions, text, code, scalar, NFKD.normalize(scalar));
            addMapping(folds, text, code, scalar, UCharacter.foldCase(scalar, true));
            int ccc = NFC.getCombiningClass(code);
            int type = UCharacter.getType(code);
            boolean punctuation = switch (type) {
                case UCharacter.CONNECTOR_PUNCTUATION, UCharacter.DASH_PUNCTUATION,
                     UCharacter.START_PUNCTUATION, UCharacter.END_PUNCTUATION,
                     UCharacter.INITIAL_PUNCTUATION, UCharacter.FINAL_PUNCTUATION,
                     UCharacter.OTHER_PUNCTUATION -> true;
                default -> false;
            };
            if (ccc != 0 || punctuation) classes.put(code, punctuation ? 255 : ccc);
            String raw = NFC.getRawDecomposition(code);
            if (raw != null && raw.codePointCount(0, raw.length()) == 2) {
                int first = raw.codePointAt(0);
                int second = raw.codePointAt(Character.charCount(first));
                if (NFC.composePair(first, second) == code) composition.put(((long) first << 21) | second, code);
            }
        }
        try (var out = output("normalize.bin")) {
            writeInt(out, expansions.size());
            writeInt(out, folds.size());
            writeInt(out, classes.size());
            writeInt(out, composition.size());
            writeMappings(out, expansions);
            writeMappings(out, folds);
            for (var item : classes.entrySet()) {
                writeInt(out, item.getKey());
                out.writeByte(item.getValue());
            }
            for (var item : composition.entrySet()) {
                out.writeLong(Long.reverseBytes(item.getKey()));
                writeInt(out, item.getValue());
            }
            text.writeTo(out);
        }
    }

    private static void addMapping(Map<Integer, Integer> entries, ByteArrayOutputStream text, int code, String original, String replacement) {
        if (original.equals(replacement)) return;
        entries.put(code, text.size());
        byte[] bytes = replacement.getBytes(StandardCharsets.UTF_8);
        text.write(bytes.length);
        text.writeBytes(bytes);
    }

    private static void writeMappings(DataOutputStream out, Map<Integer, Integer> entries) throws IOException {
        for (var item : entries.entrySet()) {
            writeInt(out, item.getKey());
            writeInt(out, item.getValue());
        }
    }

    private static DataOutputStream output(String file) throws IOException {
        return new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(Path.of("src", file))));
    }

    private static void writeInt(DataOutputStream out, int value) throws IOException {
        out.writeInt(Integer.reverseBytes(value));
    }
}
