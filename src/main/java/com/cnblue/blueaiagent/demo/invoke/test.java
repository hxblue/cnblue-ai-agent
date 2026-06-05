package com.cnblue.blueaiagent.demo.invoke;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class test {
     private  final ChatClient chatClient;

     public test(ChatClient.Builder chatClientBuilder){
         this.chatClient = chatClientBuilder.build();
     }

     @GetMapping("/ai")
     String generation(@RequestParam String userInput){
         return this.chatClient.prompt()
                 .user(userInput)
                 .call()
                 .content();
     }
}
