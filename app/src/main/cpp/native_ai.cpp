#include <jni.h>
#include <llama.h>
#include <mutex>
#include <atomic>
#include <string>
#include <vector>
#include <stdexcept>
#include <algorithm>
#include <memory>
#include <chrono>
#include <functional>

static std::mutex lock;
static std::atomic<bool> cancelled{false};
static llama_model *model=nullptr;
static std::string loaded;
static bool initialized=false;
static std::string from_java(JNIEnv *e,jstring s){
    const char *p=e->GetStringUTFChars(s,nullptr);
    if(!p)throw std::runtime_error("Invalid input");
    std::string v(p);e->ReleaseStringUTFChars(s,p);return v;
}
static void fail(JNIEnv *e,const char *s){e->ThrowNew(e->FindClass("java/io/IOException"),s);}
using Clock=std::chrono::steady_clock;
struct Deadline { Clock::time_point until; };
static bool abort_decode(void *data){return cancelled.load()||Clock::now()>=static_cast<Deadline*>(data)->until;}
static std::string generate(const std::string &path,const std::string &prompt,int maxTokens,int threads,bool selection,const std::function<void(const std::string&)> &progress){
    std::lock_guard<std::mutex> guard(lock);
    if(cancelled)throw std::runtime_error("CANCELLED");
    Deadline deadline{Clock::now()+std::chrono::seconds(selection?75:150)};
    if(!initialized){llama_backend_init();initialized=true;}
    if(!model||loaded!=path){
        if(model){llama_model_free(model);model=nullptr;}
        auto mp=llama_model_default_params();mp.n_gpu_layers=0;mp.use_mmap=true;mp.progress_callback=[](float,void *data)->bool{return !abort_decode(data);};mp.progress_callback_user_data=&deadline;
        model=llama_model_load_from_file(path.c_str(),mp);
        if(!model)throw std::runtime_error(cancelled?"CANCELLED":abort_decode(&deadline)?"TIMEOUT":"MODEL_LOAD_FAILED: invalid model or insufficient memory");
        loaded=path;
    }
    if(abort_decode(&deadline))throw std::runtime_error(cancelled?"CANCELLED":"TIMEOUT");
    const auto *vocab=llama_model_get_vocab(model);
    int n=-llama_tokenize(vocab,prompt.data(),(int)prompt.size(),nullptr,0,true,true);
    if(n<=0||n>3000-maxTokens)throw std::runtime_error("CONTEXT_LIMIT: reduce conversation");
    std::vector<llama_token> tokens(n);
    n=llama_tokenize(vocab,prompt.data(),(int)prompt.size(),tokens.data(),n,true,true);
    if(n<=0)throw std::runtime_error("TOKENIZER_FAILED");
    auto cp=llama_context_default_params();cp.n_ctx=std::clamp(((n+maxTokens+255)/256)*256,1024,3072);cp.n_batch=256;cp.n_threads=threads;cp.n_threads_batch=threads;cp.abort_callback=abort_decode;cp.abort_callback_data=&deadline;
    std::unique_ptr<llama_context,decltype(&llama_free)> ctx(llama_init_from_model(model,cp),llama_free);
    if(!ctx)throw std::runtime_error("CONTEXT_LOAD_FAILED: insufficient RAM");
    for(int i=0;i<n;i+=256){
        if(abort_decode(&deadline))throw std::runtime_error(cancelled?"CANCELLED":"TIMEOUT");
        auto batch=llama_batch_get_one(tokens.data()+i,std::min(256,n-i));
        if(llama_decode(ctx.get(),batch)!=0)throw std::runtime_error(cancelled?"CANCELLED":abort_decode(&deadline)?"TIMEOUT":"PROMPT_DECODE_FAILED");
    }
    std::unique_ptr<llama_sampler,decltype(&llama_sampler_free)> sm(llama_sampler_chain_init(llama_sampler_chain_default_params()),llama_sampler_free);
    if(selection){auto grammar=llama_sampler_init_grammar(vocab,"root ::= [0-5]","root");if(!grammar)throw std::runtime_error("GRAMMAR_FAILED");llama_sampler_chain_add(sm.get(),grammar);llama_sampler_chain_add(sm.get(),llama_sampler_init_greedy());}else{
    llama_sampler_chain_add(sm.get(),llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sm.get(),llama_sampler_init_top_p(.9f,1));
    llama_sampler_chain_add(sm.get(),llama_sampler_init_temp(.35f));
    llama_sampler_chain_add(sm.get(),llama_sampler_init_dist(42));}
    std::string out;auto last=Clock::now();
    for(int i=0;i<maxTokens;i++){
        if(abort_decode(&deadline))throw std::runtime_error(cancelled?"CANCELLED":"TIMEOUT");
        auto token=llama_sampler_sample(sm.get(),ctx.get(),-1);
        if(llama_vocab_is_eog(vocab,token))break;
        char b[512];int len=llama_token_to_piece(vocab,token,b,sizeof(b),0,false);
        if(len>0)out.append(b,len);
        if(selection && out.size()==1 && out[0]>='0' && out[0]<='5'){progress(out);return out;}
        if(i==0||Clock::now()-last>=std::chrono::milliseconds(100)){progress(out);last=Clock::now();}
        auto batch=llama_batch_get_one(&token,1);
        if(llama_decode(ctx.get(),batch)!=0)throw std::runtime_error(cancelled?"CANCELLED":abort_decode(&deadline)?"TIMEOUT":"TOKEN_DECODE_FAILED");
    }
    progress(out);
    if(out.empty())throw std::runtime_error("EMPTY_RESPONSE");
    return out;
}
extern "C" JNIEXPORT jbyteArray JNICALL Java_br_band2_studio_LocalAI_generateNative(JNIEnv *e,jclass,jstring path,jstring prompt,jint n,jint threads,jboolean selection,jobject listener){
    try{
        jmethodID method=nullptr;if(listener){jclass cls=e->GetObjectClass(listener);method=e->GetMethodID(cls,"onBytes","([B)V");e->DeleteLocalRef(cls);}
        auto emit=[&](const std::string &s){if(!method||s.empty()||e->ExceptionCheck())return;auto a=e->NewByteArray((jsize)s.size());if(!a)return;e->SetByteArrayRegion(a,0,(jsize)s.size(),reinterpret_cast<const jbyte*>(s.data()));e->CallVoidMethod(listener,method,a);e->DeleteLocalRef(a);if(e->ExceptionCheck())throw std::runtime_error("CALLBACK_FAILED");};
        auto out=generate(from_java(e,path),from_java(e,prompt),std::clamp((int)n,1,768),std::clamp((int)threads,1,6),selection==JNI_TRUE,emit);
        auto a=e->NewByteArray((jsize)out.size());if(a)e->SetByteArrayRegion(a,0,(jsize)out.size(),reinterpret_cast<const jbyte*>(out.data()));return a;
    }catch(const std::exception &ex){if(!e->ExceptionCheck())fail(e,ex.what());return nullptr;}catch(...){if(!e->ExceptionCheck())fail(e,"NATIVE_INFERENCE_FAILED");return nullptr;}
}
extern "C" JNIEXPORT void JNICALL Java_br_band2_studio_LocalAI_cancelNative(JNIEnv*,jclass){cancelled=true;}
extern "C" JNIEXPORT void JNICALL Java_br_band2_studio_LocalAI_resetNative(JNIEnv*,jclass){cancelled=false;}
extern "C" JNIEXPORT void JNICALL Java_br_band2_studio_LocalAI_unloadNative(JNIEnv*,jclass){std::unique_lock<std::mutex> guard(lock,std::try_to_lock);if(guard.owns_lock()&&model){llama_model_free(model);model=nullptr;loaded.clear();}}
