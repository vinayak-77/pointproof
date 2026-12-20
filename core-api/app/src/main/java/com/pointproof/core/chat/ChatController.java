package com.pointproof.core.chat;

import com.pointproof.core.chat.ChatService.AiRequest;
import com.pointproof.core.chat.ChatService.Answer;
import com.pointproof.core.chat.ChatService.ChatAsk;
import com.pointproof.core.chat.ChatService.Conversation;
import com.pointproof.core.chat.ChatService.Status;
import com.pointproof.core.chat.ChatService.Thread;
import com.pointproof.core.security.CurrentUser;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/** F6: the signed-in user's chat. A turn is checked here first (quota, budget), then streamed from the AI service. */
@RestController
public class ChatController {

    private final ChatService chats;
    private final AiTurnRelay relay;

    public ChatController(ChatService chats, AiTurnRelay relay) {
        this.chats = chats;
        this.relay = relay;
    }

    @GetMapping("/api/v1/me/chat/status")
    public Status status() {
        return chats.status(CurrentUser.id());
    }

    /**
     * One question, answered as Server-Sent Events: conversation, then status lines while tools run, then one
     * checked answer, then done. Problems found before streaming (quota, budget, empty question) are plain JSON
     * errors with their status code.
     */
    @PostMapping("/api/v1/me/chat")
    public ResponseEntity<StreamingResponseBody> ask(@RequestBody ChatAsk body) {
        AiRequest request = chats.start(CurrentUser.id(), body);
        StreamingResponseBody stream = out -> relay.relay(request, out);
        return ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM).cacheControl(CacheControl.noStore())
                .header("X-Accel-Buffering", "no").body(stream);
    }

    @GetMapping("/api/v1/me/chats")
    public List<Conversation> conversations() {
        return chats.conversations(CurrentUser.id());
    }

    @GetMapping("/api/v1/me/chats/{id}")
    public Thread thread(@PathVariable long id) {
        return chats.thread(CurrentUser.id(), id);
    }

    @DeleteMapping("/api/v1/me/chats/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        chats.delete(CurrentUser.id(), id);
    }

    /** The AI service stores the checked answer of a turn before sending it to the browser. */
    @PostMapping("/internal/chat/answers")
    @ResponseStatus(HttpStatus.CREATED)
    public void answer(@RequestBody Answer body) {
        chats.saveAnswer(body);
    }
}
