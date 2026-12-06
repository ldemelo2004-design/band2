#include <jni.h>
#include <llama.h>
#include <mutex>
#include <atomic>
#include <string>
#include <vector>
#include <stdexcept>
#include <algorithm>
#include <memory>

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
static std::string generate(const std::string &path,const std::string &prompt,int maxTokens){
    std::lock_guard<std::mutex> guard(lock);
    cancelled=false;
    if(!initialized){llama_backend_init();initialized=true;}
    if(!model||loaded!=path){
        if(model){llama_model_free(model);model=nullptr;}
        auto mp=llama_model_default_params();mp.n_gpu_layers=0;mp.use_mmap=true;
        model=llama_model_load_from_file(path.c_str(),mp);
        if(!model)throw std::runtime_error("MODEL_LOAD_FAILED: invalid model or insufficient memory");
        loaded=path;
    }
    const auto *vocab=llama_model_get_vocab(model);
    int n=-llama_tokenize(vocab,prompt.data(),(int)prompt.size(),nullptr,0,true,true);
    if(n<=0||n>3000-maxTokens)throw std::runtime_error("CONTEXT_LIMIT: reduce conversation");
    std::vector<llama_token> tokens(n);
    n=llama_tokenize(vocab,prompt.data(),(int)prompt.size(),tokens.data(),n,true,true);
    if(n<=0)throw std::runtime_error("TOKENIZER_FAILED");
    auto cp=llama_context_default_params();cp.n_ctx=3072;cp.n_batch=512;cp.n_threads=3;cp.n_threads_batch=3;
    std::unique_ptr<llama_context,decltype(&llama_free)> ctx(llama_init_from_model(model,cp),llama_free);
    if(!ctx)throw std::runtime_error("CONTEXT_LOAD_FAILED: insufficient RAM");
    for(int i=0;i<n;i+=512){
        if(cancelled)throw std::runtime_error("CANCELLED");
        auto batch=llama_batch_get_one(tokens.data()+i,std::min(512,n-i));
        if(llama_decode(ctx.get(),batch)!=0)throw std::runtime_error("PROMPT_DECODE_FAILED");
    }
    std::unique_ptr<llama_sampler,decltype(&llama_sampler_free)> sm(llama_sampler_chain_init(llama_sampler_chain_default_params()),llama_sampler_free);
    llama_sampler_chain_add(sm.get(),llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sm.get(),llama_sampler_init_top_p(.9f,1));
    llama_sampler_chain_add(sm.get(),llama_sampler_init_temp(.35f));
    llama_sampler_chain_add(sm.get(),llama_sampler_init_dist(42));
    std::string out;
    for(int i=0;i<maxTokens;i++){
        if(cancelled)throw std::runtime_error("CANCELLED");
        auto token=llama_sampler_sample(sm.get(),ctx.get(),-1);
        if(llama_vocab_is_eog(vocab,token))break;
        char b[512];int len=llama_token_to_piece(vocab,token,b,sizeof(b),0,false);
        if(len>0)out.append(b,len);
        auto batch=llama_batch_get_one(&token,1);
        if(llama_decode(ctx.get(),batch)!=0)throw std::runtime_error("TOKEN_DECODE_FAILED");
    }
    if(out.empty())throw std::runtime_error("EMPTY_RESPONSE");
    return out;
}
extern "C" JNIEXPORT jbyteArray JNICALL Java_br_band2_studio_LocalAI_generateNative(JNIEnv *e,jclass,jstring path,jstring prompt,jint n){
    try{auto out=generate(from_java(e,path),from_java(e,prompt),std::clamp((int)n,1,768));auto a=e->NewByteArray((jsize)out.size());if(a)e->SetByteArrayRegion(a,0,(jsize)out.size(),reinterpret_cast<const jbyte*>(out.data()));return a;}
    catch(const std::exception &ex){fail(e,ex.what());return nullptr;}catch(...){fail(e,"NATIVE_INFERENCE_FAILED");return nullptr;}
}
extern "C" JNIEXPORT void JNICALL Java_br_band2_studio_LocalAI_cancelNative(JNIEnv*,jclass){cancelled=true;}
