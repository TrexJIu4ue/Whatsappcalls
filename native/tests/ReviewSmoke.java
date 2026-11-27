import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.GZIPInputStream;
import kotlin.Unit;
import kz.pronovation.capture.review.*;

/** Optional host inference smoke test. Takes paths to Whisper, Qwen and the bundled demo asset. */
public final class ReviewSmoke {
    public static void main(String[] args) throws Exception {
        Path wav = Files.createTempFile("call-review-", ".wav");
        try {
            try (InputStream in = new GZIPInputStream(Files.newInputStream(Path.of(args[2])))) {
                Files.copy(in, wav, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            List<Line> lines = SpeechKt.recognize(new File(args[0]), wav.toFile(), p -> Unit.INSTANCE);
            List<Finding> findings = CardsKt.analyzeCard(new File(args[1]), lines, (part, count) -> Unit.INSTANCE);
            if (lines.isEmpty() || findings.stream().map(Finding::getField).distinct().count() != 4) {
                throw new AssertionError("Expected a transcript and four populated demo fields");
            }
            for (Finding item : findings) {
                Line line = lines.get(item.getSource());
                if (!line.getText().toLowerCase(java.util.Locale.ROOT).contains(item.getSummary().toLowerCase(java.util.Locale.ROOT))) throw new AssertionError("Unsupported finding");
                System.out.println(CardsKt.getCardTitles().get(item.getField()) + " · " + line.getTime() + " · " + item.getSummary());
            }
        } finally { Files.deleteIfExists(wav); }
    }
}
