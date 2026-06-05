package com.cnblue.blueaiagent.agent;

import cn.hutool.core.util.StrUtil;
import com.cnblue.blueaiagent.agent.model.AgentState;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * 抽象基础代理类，用于管理代理状态和执行流程。
 *
 * 提供状态转换、内存管理和基于步骤的执行循环的基础功能。
 * 子类必须实现step方法。
 */
@Data
@Slf4j
public abstract class BaseAgent {
     // 核心属性
     private  String name;

     // 提示词
     private String systemPrompt;
     private String nextStepPrompt;

     //代理状态
     private AgentState state = AgentState.IDLE;

     //  执行步骤控制
     private int currentStep = 0 ;
     private int maxSteps = 10 ;

     // LLM 大模型
     private ChatClient chatClient;

     // Memory 记忆（需要自主维护上下文）
     private List<Message> messageList = new ArrayList<>();


    /**
     * 运行代理
     * @param  userPrompt
     * @return 执行结果
     */
     public String run(String userPrompt){
         // 1. 基础校验
         if(this.state != AgentState.IDLE){
             throw new RuntimeException("Cannot run agent from state: " + this.state);
         }
         if(StrUtil.isBlank(userPrompt)){
             throw  new RuntimeException("Cannot run agent with empty user prompt");
         }

         //2. 执行,更改状态
         this.state = AgentState.RUNNING;
         // 记录消息上下文
         messageList.add(new UserMessage(userPrompt));
         // 保存结果列表
         List<String> results = new ArrayList<>();

         try{
             // 执行循环
             for(int i = 0 ;i < maxSteps && state != AgentState.FINISHED ; i++){
                 int stepNumber = i + 1;
                 currentStep = stepNumber;

                 log.info("Executing step {}/{}" , stepNumber , maxSteps);

                 // 单步执行
                 String stepResult = step();
                 String result = "Step " + stepNumber + ": " + stepResult;
                 results.add(result);
             }

             //检查是否超出步骤限制
             if(currentStep >= maxSteps){
                 state = AgentState.FINISHED;
                 results.add("Terminated: Reached max steps(" + maxSteps + ")");
             }

             return  String.join("\n" , results);

         } catch (Exception e){
             state = AgentState.ERROR;
             log.error("error executing agent" , e);
             return  "执行错误" + e.getMessage();
         } finally {
             // 3. 清理资源
             this.cleanup();
         }

     }


    /**
     * 运行代理(流式输出)
     * @param  userPrompt
     * @return 执行结果
     */
    public SseEmitter runStream(String userPrompt){
        //创建一个超时时间较长的SseEmitter
        SseEmitter sseEmitter = new SseEmitter(300000L);// 5分钟超时

        // 使用线程异步处理，避免阻塞主线程
        CompletableFuture.runAsync( () -> {
            // 1. 基础校验
            try {
                if(this.state != AgentState.IDLE){
                    sendSseEvent(sseEmitter, "error", "错误：无法从状态运行代理：" + this.state);
                    sseEmitter.complete();
                    return;
                }
                if(StrUtil.isBlank(userPrompt)){
                    sendSseEvent(sseEmitter, "error", "错误：不能使用空提示词运行代理");
                    sseEmitter.complete();
                    return;
                }

            } catch (Exception e){
                sseEmitter.completeWithError(e);
            }



            //2. 执行,更改状态
            this.state = AgentState.RUNNING;
            // 记录消息上下文
            messageList.add(new UserMessage(userPrompt));
            // 保存结果列表
            List<String> results = new ArrayList<>();

            try{
                // 执行循环
                for(int i = 0 ;i < maxSteps && state != AgentState.FINISHED ; i++){
                    int stepNumber = i + 1;
                    currentStep = stepNumber;

                    log.info("Executing step {}/{}" , stepNumber , maxSteps);

                    // 单步执行
                    String stepResult = step();
                    String result = "Step " + stepNumber + ": " + stepResult;
                    results.add(result);

                    // 输出当前每一步的结果到SSE
                    sendSseEvent(sseEmitter, "step", result);
                }

                //检查是否超出步骤限制
                if(currentStep >= maxSteps){
                    state = AgentState.FINISHED;
                    results.add("Terminated: Reached max steps(" + maxSteps + ")");
                    sendSseEvent(sseEmitter, "complete", "执行结束，达到最大步骤(" + maxSteps +")");
                }

                //正常完成
                sseEmitter.complete();

            } catch (Exception e){
                state = AgentState.ERROR;
                log.error("error executing agent" , e);
                try {
                    sendSseEvent(sseEmitter, "error", "执行错误" + e.getMessage());
                    sseEmitter.complete();
                } catch (IOException ex) {
                    throw new RuntimeException(ex);
                }
            } finally {
                // 3. 清理资源
                this.cleanup();
            }
        });

        // 设置超时回调
        sseEmitter.onTimeout(() ->{
            this.state = AgentState.ERROR;
            this.cleanup();
            log.warn("SSE connection timeout");
        });
        // 设置完成回调
        sseEmitter.onCompletion(() -> {
            if(this.state == AgentState.RUNNING){
                this.state =AgentState.FINISHED;
            }
            this.cleanup();
            log.info("SSE connection completed");
        });

        return sseEmitter;

    }

    /**
     * 定义单个步骤
     * @return
     */
    public abstract String step();

    public Flux<ServerSentEvent<String>> runStreamFlux(String userPrompt) {
        return Flux.create(sink -> CompletableFuture.runAsync(() -> {
            try {
                if (this.state != AgentState.IDLE) {
                    sink.next(buildSseEvent("error", "Cannot run agent from state: " + this.state));
                    sink.complete();
                    return;
                }
                if (StrUtil.isBlank(userPrompt)) {
                    sink.next(buildSseEvent("error", "Cannot run agent with empty user prompt"));
                    sink.complete();
                    return;
                }

                this.state = AgentState.RUNNING;
                messageList.add(new UserMessage(userPrompt));

                for (int i = 0; i < maxSteps && state != AgentState.FINISHED; i++) {
                    int stepNumber = i + 1;
                    currentStep = stepNumber;

                    log.info("Executing step {}/{}", stepNumber, maxSteps);

                    String stepResult = step();
                    String result = "Step " + stepNumber + ": " + stepResult;

                    sink.next(buildSseEvent("step", result));
                    log.info("Pushed step {} to SSE stream", stepNumber);
                }

                if (currentStep >= maxSteps) {
                    state = AgentState.FINISHED;
                    sink.next(buildSseEvent("complete", "Terminated: Reached max steps(" + maxSteps + ")"));
                }

                sink.complete();
            } catch (Exception e) {
                state = AgentState.ERROR;
                log.error("error executing agent", e);
                sink.next(buildSseEvent("error", "Execution error: " + e.getMessage()));
                sink.complete();
            } finally {
                this.cleanup();
            }
        }));
    }

    private void sendSseEvent(SseEmitter sseEmitter, String eventName, String data) throws IOException {
        sseEmitter.send(SseEmitter.event()
                .name(eventName)
                .data(data)
                .reconnectTime(3000));
    }

    private ServerSentEvent<String> buildSseEvent(String eventName, String data) {
        return ServerSentEvent.<String>builder()
                .event(eventName)
                .data(data)
                .build();
    }

    /**
     * 清理资源
     */
    protected void cleanup(){
         //子类可以重写此方法来清理资源
    }


}

