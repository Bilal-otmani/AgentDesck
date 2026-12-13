package ma.agentdesk.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class PolicyLoader implements ApplicationRunner {
    private final VectorStore vectorStore;
    private final Path directory;
    public PolicyLoader(VectorStore vectorStore, @Value("${agentdesk.policy.directory:./policies}") String directory) {
        this.vectorStore=vectorStore; this.directory=Path.of(directory);
    }
    @Override public void run(ApplicationArguments args) throws IOException {
        if (!Files.isDirectory(directory)) return;
        try (var files=Files.list(directory)) {
            List<Document> docs=files.filter(Files::isRegularFile).filter(p -> p.toString().endsWith(".md") || p.toString().endsWith(".txt"))
                    .map(p -> { try { return new Document(Files.readString(p), Map.of("source",p.getFileName().toString())); }
                        catch(IOException e) { throw new java.io.UncheckedIOException(e); } }).toList();
            if (!docs.isEmpty()) vectorStore.add(docs);
        }
    }
}
