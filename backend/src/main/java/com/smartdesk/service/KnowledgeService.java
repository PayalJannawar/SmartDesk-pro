package com.smartdesk.service;

import com.smartdesk.dsa.Trie;
import com.smartdesk.model.KnowledgeArticle;
import com.smartdesk.repo.KnowledgeArticleRepository;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Knowledge base whose titles are indexed in a TRIE (word-prefix search). */
@Service
@RequiredArgsConstructor
public class KnowledgeService {
    private final KnowledgeArticleRepository repo;
    private final Trie trie = new Trie();

    public synchronized void reindex() {
        trie.clear();
        for (KnowledgeArticle a : repo.findAll()) trie.insert(a.getId(), a.getTitle() + " " + (a.getTags() == null ? "" : a.getTags()));
    }

    public synchronized List<KnowledgeArticle> search(String q) {
        if (q == null || q.isBlank()) return repo.findAll();
        List<KnowledgeArticle> out = new ArrayList<>();
        for (Long id : trie.search(q)) repo.findById(id).ifPresent(out::add);
        return out;
    }

    public synchronized List<Trie.Step> trace(String word) { return trie.trace(word); }

    public KnowledgeArticle save(KnowledgeArticle a) {
        KnowledgeArticle s = repo.save(a);
        reindex();
        return s;
    }

    public void delete(Long id) {
        repo.deleteById(id);
        reindex();
    }
}
