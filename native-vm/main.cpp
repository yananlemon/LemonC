#include <algorithm>
#include <array>
#include <charconv>
#include <cmath>
#include <codecvt>
#include <cstdint>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <locale>
#include <memory>
#include <sstream>
#include <stdexcept>
#include <unordered_map>
#include <variant>
#include <vector>
#ifdef _WIN32
#include <fcntl.h>
#include <io.h>
#include <windows.h>
#endif
using namespace std;
namespace fs = std::filesystem;
using Text = u16string;
using String = shared_ptr<const Text>;
struct Array;
using Ref = shared_ptr<Array>;
using Value = variant<int32_t,float,double,String,Ref>;
struct Array { vector<Value> items; };
#include "unicode.inc"
#define OP(id,name,count) id,
enum Op {
#include "ops.inc"
};
#undef OP
#define OP(id,name,count) {name,{id,count}},
const unordered_map<string,pair<Op,int>> ops = {
#include "ops.inc"
};
#undef OP

void check(bool ok,const string& msg) { if(!ok) throw runtime_error(msg); }
Text decode(const string& s) {
    wstring_convert<codecvt_utf8_utf16<char16_t>,char16_t> cv;
    auto t=cv.from_bytes(s);
    check(cv.converted()==s.size(),"Incomplete UTF-8");
    return t;
}
string encode(const Text& t) {
    return wstring_convert<codecvt_utf8_utf16<char16_t>,char16_t>().to_bytes(t);
}
string readFile(const fs::path& p) {
    ifstream in(p,ios::binary);
    check(bool(in),"Cannot read "+p.u8string());
    ostringstream out;
    out<<in.rdbuf();
    return out.str();
}
int integer(const string& s) {
    int n=0;
    auto end=s.data()+s.size();
    auto r=from_chars(s.data()+(!s.empty() && s[0]=='+'),end,n);
    check(r.ec==errc() && r.ptr==end && s.find("+-")!=0,"Invalid integer: "+s);
    return n;
}
double real(const string& s) {
    size_t used=0;
    double v=stod(s,&used);
    check(used==s.size(),"Bad number");
    return v;
}
Value literal(string s) {
    if(s=="true" || s=="false") return int(s=="true");
    if(!s.empty() && s[0]=='"') {
        check(s.size()>=2 && s.back()=='"',"Bad string");
        string out;
        for(size_t i=1;i+1<s.size();++i) {
            char ch=s[i];
            if(ch=='\\') {
                ch=s.at(++i);
                if(ch=='n') ch='\n';
                else if(ch=='t') ch='\t';
                else if(ch=='r') ch='\r';
                else check(ch=='"'||ch=='\\',"Bad escape");
            }
            out+=ch;
        }
        return make_shared<Text>(decode(out));
    }
    if(s.at(0)=='#') s.erase(0,1);
    char last=s.at(s.size()-1);
    if(last=='f'||last=='F') return float(real(s.substr(0,s.size()-1)));
    if(last=='d'||last=='D') return real(s.substr(0,s.size()-1));
    if(s.find_first_of(".eE")!=string::npos) return real(s);
    return integer(s);
}
string trimmed(const string& s) {
    auto start=s.find_first_not_of(" \t\r");
    return start==string::npos ? "" : s.substr(start,s.find_last_not_of(" \t\r")-start+1);
}
vector<string> operands(const string& s) {
    vector<string> result;
    bool quote=false;
    size_t start=0;
    for(size_t i=0;i<s.size();i++) {
        if(quote && s[i]=='\\') ++i;
        else if(s[i]=='"') quote=!quote;
        else if(!quote && s[i]==',') {
            result.push_back(trimmed(s.substr(start,i-start)));
            start=i+1;
        }
    }
    check(!quote,"Unterminated string");
    if(!s.empty()) result.push_back(trimmed(s.substr(start)));
    return result;
}
struct Function {
    string name;
    int entry,params,locals;
    unordered_map<string,int> labels;
};
struct Instruction {
    Op op;
    array<int,5> args{};
    int line;
};
struct Program {
    vector<Function> functions;
    unordered_map<string,int> names;
    vector<Instruction> code;
    vector<Value> constants;
    explicit Program(const string& data) {
        struct Fix {int pc,arg,fn; string key;};
        vector<Fix> fixes;
        istringstream input(data);
        string line;
        int fn=-1,num=0;
        while(getline(input,line)) {
            num++;
            bool quoted=false;
            for(size_t i=0;i<line.size();i++) {
                if(quoted && line[i]=='\\') ++i;
                else if(line[i]=='"') quoted=!quoted;
                else if(!quoted && line[i]==';') {line.resize(i); break;}
            }
            line=trimmed(line);
            if(line.empty()) continue;
            istringstream words(line);
            string name;
            words>>name;
            if(name==".class"||name==".version") continue;
            if(name==".func") {
                string key,ret;
                int p,l;
                check(fn<0 && bool(words>>key>>p>>l>>ret) && p>=0 && l>=0 && int64_t(p)+l<1048576,"Bad .func");
                fn=int(functions.size());
                check(names.emplace(key,fn).second,"Duplicate function "+key);
                functions.push_back({key,int(code.size()),p,l,{}});
                continue;
            }
            check(fn>=0,"Outside function at "+to_string(num));
            auto& f=functions[fn];
            if(name==".end") {
                check(int(code.size())>f.entry && (code.back().op==RET||code.back().op==JMP||code.back().op==EXIT),"Missing terminator");
                for(auto& l:f.labels) check(l.second<int(code.size()),"Empty label");
                fn=-1;
                continue;
            }
            if(line.back()==':') {
                check(f.labels.emplace(line.substr(0,line.size()-1),int(code.size())).second,"Duplicate label");
                continue;
            }
            auto it=ops.find(name);
            check(it!=ops.end(),"Unknown opcode "+name);
            auto [op,count]=it->second;
            auto parts=operands(trimmed(line.substr(name.size())));
            check(int(parts.size())==count,"Wrong arity at "+to_string(num));
            Instruction inst{op,{},num};
            for(int i=0;i<count;i++) {
                auto s=parts[i];
                check(!s.empty(),"Missing operand");
                if(op==CALL || (op>=JMP && op<=JLE && i==count-1)) {
                    if(op==CALL && s[0]=='_') s.erase(0,1);
                    fixes.push_back({int(code.size()),i,fn,s});
                } else if(s=="_RetVal") inst.args[i]=0;
                else if(s[0]=='-' || isdigit(static_cast<unsigned char>(s[0]))) {
                    int offset=integer(s);
                    check(offset<0 && offset>=-(f.params+f.locals+1) && offset!=-f.locals-1,"Invalid stack slot");
                    inst.args[i]=offset;
                } else {
                    constants.push_back(literal(s));
                    inst.args[i]=int(constants.size());
                }
            }
            code.push_back(inst);
        }
        check(fn<0 && names.count("main") && functions[names.at("main")].params==0,"Invalid main or missing .end");
        for(auto& fix:fixes) {
            auto& inst=code[fix.pc];
            auto& map=inst.op==CALL ? names : functions[fix.fn].labels;
            check(map.count(fix.key),"Unknown target "+fix.key);
            inst.args[fix.arg]=map.at(fix.key);
        }
    }
};

template<class T> string formatted(T x) {
    if(isnan(x)) return "NaN";
    if(isinf(x)) return x<0?"-Infinity":"Infinity";
    bool exp=x!=0 && (abs(x)<T(0.001) || abs(x)>=T(10000000));
    char buf[128];
    auto end=to_chars(buf,buf+sizeof buf,x,exp?chars_format::scientific:chars_format::fixed);
    check(end.ec==errc(),"Number format");
    string s(buf,end.ptr);
    auto e=s.find('e');
    string mantissa=s.substr(0,e);
    if(mantissa.find('.')==string::npos) mantissa+=".0";
    if(exp) mantissa+="E"+to_string(integer(s.substr(e+1)));
    return mantissa;
}
double number(const Value& v) {
    if(auto i=get_if<int32_t>(&v)) return *i;
    if(auto f=get_if<float>(&v)) return *f;
    return get<double>(v);
}
Value arithmetic(Op op,const Value& a,const Value& b) {
    if(auto i=get_if<int32_t>(&a)) {
        int64_t x=*i,y=get<int32_t>(b);
        if((op==DIV||op==MOD)&&!y) throw runtime_error("Division by zero");
        switch(op) {
            case ADD:return int32_t(x+y);
            case SUB:return int32_t(x-y);
            case MUL:return int32_t(x*y);
            case DIV:return int32_t(x/y);
            default:return int32_t(x%y);
        }
    }
    double x=number(a),y=number(b);
    check(op!=MOD,"Non-integer remainder");
    double r=op==ADD?x+y:op==SUB?x-y:op==MUL?x*y:x/y;
    if(holds_alternative<float>(a)) return float(r);
    return r;
}
int checked(int index,int size) {
    if(index<0 || index>=size) throw runtime_error("Index "+to_string(index)+" outside length "+to_string(size));
    return index;
}
struct Input {
    bool after=false;
    Value read(Op op) {
        string s;
        if(op==READ_LINE) {
            if(after) {
                while(cin.peek()==' ' || cin.peek()=='\t') cin.get();
                if(cin.peek()=='\r') cin.get();
                if(cin.peek()=='\n') cin.get();
            }
            after=false;
            check(bool(getline(cin,s)),"End of input");
            if(!s.empty() && s.back()=='\r') s.pop_back();
            return make_shared<Text>(decode(s));
        }
        check(bool(cin>>s),"End of input");
        after=true;
        if(op==READ_INT) return integer(s);
        if(op==READ_DOUBLE) {
            double x=real(s);
            check(isfinite(x) && s.find_first_not_of("0123456789+-.eE")==string::npos,"Bad double");
            return x;
        }
        auto t=decode(s);
        check(t.size()==1,"Expected one char");
        return int(t[0]);
    }
};
struct VM {
    const Program& p;
    struct Frame {int pc,fp,start;};
    vector<Frame> frames;
    vector<Value> stack;
    Value ret;
    int pc=0,fp=0;
    Input input;
    string sourceName;
    String source;
    Text output;
    bool interactive=false;
    void flushOutput() {
        if(interactive && !output.empty()) {
            cout<<encode(output)<<flush;
            output.clear();
        }
    }
    explicit VM(const Program& program):p(program) {}
    void call(int id) {
        auto& f=p.functions.at(id);
        int start=int(stack.size())-f.params;
        check(start>=fp && stack.size()+f.locals+1<=1048576,"Invalid call frame");
        frames.push_back({pc,fp,start});
        stack.resize(stack.size()+1+f.locals);
        fp=int(stack.size());
        pc=f.entry;
    }
    Value& dest(int addr) {
        if(addr>0) throw runtime_error("Cannot write to a constant");
        return addr==0?ret:stack.at(fp+addr);
    }
    const Value& val(int addr) {
        return addr>0?p.constants.at(addr-1):dest(addr);
    }
    void execute(const Instruction& ins) {
        auto& a=ins.args;
        auto v=[&](int i)->const Value& {return val(a[i]);};
        auto n=[&](int i){return get<int32_t>(v(i));};
        auto str=[&](int i)->const Text& {return *get<String>(v(i));};
        auto arr=[&](int i)->vector<Value>& {return get<Ref>(v(i))->items;};
        auto put=[&](Value x){dest(a[0])=move(x);};
        Op op=ins.op;
        switch(op) {
        case MOV:put(v(1));break;
        case ADD:case SUB:case MUL:case DIV:case MOD:put(arithmetic(op,v(0),v(1)));break;
        case INC:case DEC:
            put(arithmetic(op==INC?ADD:SUB,v(0),1));break;
        case NEG:
            if(holds_alternative<float>(v(0))) put(-get<float>(v(0)));
            else if(holds_alternative<double>(v(0))) put(-get<double>(v(0)));
            else put(int32_t(-int64_t(n(0))));
            break;
        case NOT:put(int(n(0)==0));break;
        case I2F:put(float(n(1)));break;
        case I2D:case F2D:put(number(v(1)));break;
        case JMP:pc=a[0];break;
        case JE:case JNE:case JL:case JG:case JLE:case JGE:{
            double x,y;
            if(holds_alternative<String>(v(0))) { x=str(0).compare(str(1));y=0; }
            else { x=number(v(0));y=number(v(1)); }
            if(op==JE?x==y:op==JNE?x!=y:op==JL?x<y:op==JG?x>y:op==JLE?x<=y:x>=y) pc=a[2];
            break;
        }
        case PUSH:{
            if(stack.size()>=1048576) throw runtime_error("Stack overflow");
            Value x=v(0);
            stack.push_back(move(x));break;
        }
        case POP:
            check(int(stack.size())>fp,"Stack underflow");
            put(stack.back());stack.pop_back();break;
        case CALL:call(a[0]);break;
        case RET:{
            auto frame=frames.back();frames.pop_back();
            stack.resize(frame.start);fp=frame.fp;pc=frame.pc;break;
        }
        case EXIT:frames.clear();break;
        case NEW_ARR:{
            int len=n(1);
            check(len>=0 && len<=16777216,"Invalid array length");
            Value initial=0;
            if(str(2)==u"STRING_ARRAY") initial=make_shared<Text>();
            else if(str(2)==u"FLOAT_ARRAY") initial=0.f;
            else if(str(2)==u"DOUBLE_ARRAY") initial=0.;
            else check(str(2)==u"INT_ARRAY"||str(2)==u"BOOL_ARRAY","Unknown array type");
            auto ref=make_shared<Array>();ref->items.assign(len,initial);put(ref);break;
        }
        case ARR_GET:put(arr(1).at(checked(n(2),int(arr(1).size()))));break;
        case ARR_SET:{
            auto& cell=arr(0).at(checked(n(1),int(arr(0).size())));
            if(cell.index()!=v(2).index()) throw runtime_error("Array type mismatch");
            cell=v(2);break;
        }
        case ARR_LEN:put(int(arr(1).size()));break;
        case ARR_INDEX:put(checked(n(1),n(2)));break;
        case MATRIX_SIZE:{
            int64_t size=int64_t(n(1))*n(2);
            check(n(1)>=0 && n(2)>=0 && size<=INT32_MAX,"Invalid dimensions");
            put(int(size));break;
        }
        case MATRIX_INDEX:{
            int64_t index=int64_t(checked(n(1),n(3)))*n(4)+checked(n(2),n(4));
            check(index<=INT32_MAX,"Matrix index overflow");put(int(index));break;
        }
        case READ_TEXT:
            check(source && encode(str(1))==sourceName,"Only the current source buffer is readable");
            put(source);break;
        case STR_LEN:put(int(str(1).size()));break;
        case STR_AT:put(int(str(1).at(checked(n(2),int(str(1).size())))));break;
        case STR_CAT:put(make_shared<Text>(str(1)+str(2)));break;
        case STR_EQ:put(int(str(1)==str(2)));break;
        case STR_SLICE:{
            int l=n(2),r=n(3);
            if(l<0||r<l||r>int(str(1).size())) throw runtime_error("Invalid substring");
            put(make_shared<Text>(str(1).substr(l,r-l)));break;
        }
        case IS_LETTER:put(int((upper_bound(begin(letters),end(letters),n(1))-begin(letters))%2));break;
        case IS_DIGIT:put(int((upper_bound(begin(numbers),end(numbers),n(1))-begin(numbers))%2));break;
        case READ_INT:case READ_CHAR:case READ_LINE:case READ_DOUBLE:flushOutput();put(input.read(op));break;
        case PRINT_CHAR:output+=char16_t(n(0));break;
        case PRINT_NL:output+=u'\n';break;
        case PRINT:
            if(holds_alternative<String>(v(0))) output+=str(0);
            else if(holds_alternative<float>(v(0))) output+=decode(formatted(get<float>(v(0))));
            else if(holds_alternative<double>(v(0))) output+=decode(formatted(get<double>(v(0))));
            else output+=decode(to_string(n(0)));
            break;
        }
    }
    string run(const string& file="",const string& contents="") {
        sourceName=file;
        if(!file.empty()) source=make_shared<Text>(decode(contents));
        call(p.names.at("main"));
        uint64_t budget=100000000;
        while(!frames.empty()) {
            if(!budget--) throw runtime_error("Instruction limit reached");
            auto& ins=p.code.at(pc++);
            try { execute(ins); }
            catch(const exception& e) {flushOutput();throw runtime_error("LBC line "+to_string(ins.line)+": "+e.what());}
        }
        return encode(output);
    }
};

string compile(const fs::path& dir,const string& source) {
    Program front(readFile(dir/"front.lbc"));
    string ir=VM(front).run("GenerateIR.lemon",source);
    if(ir.rfind("CLASS ",0)!=0) throw runtime_error(ir);
    Program back(readFile(dir/"back.lbc"));
    auto code=VM(back).run("input.ir",ir);
    if(code.size()<5 || code.substr(code.size()-5)!=".end\n") throw runtime_error("Backend failed: "+code.substr(code.size()>128?code.size()-128:0));
    return code;
}
#ifdef _WIN32
struct ConsoleEncoding {
    UINT in=GetConsoleCP(),out=GetConsoleOutputCP();
    ConsoleEncoding() {
        if(in) SetConsoleCP(CP_UTF8);
        if(out) SetConsoleOutputCP(CP_UTF8);
    }
    ~ConsoleEncoding() {
        if(in) SetConsoleCP(in);
        if(out) SetConsoleOutputCP(out);
    }
};
int wmain(int argc,wchar_t** argv) {
    ConsoleEncoding encoding;
    _setmode(_fileno(stdout),_O_BINARY);
#else
int main(int argc,char** argv) {
#endif
    try {
        if(argc<3) throw runtime_error("Usage: lemon run file.lemon | build file.lemon out.lbc | exec file.lbc");
        fs::path input(argv[2]);
        string command=fs::path(argv[1]).u8string();
        string text=readFile(input);
        if(command=="exec" && argc==3) {
            Program p(text);
            VM vm(p);
            vm.interactive=true;
            cout<<vm.run();
        } else {
            check((command=="run" && argc==3)||(command=="build" && argc==4),"Invalid command");
#ifdef _WIN32
            vector<wchar_t> path(32768);
            DWORD len=GetModuleFileNameW(nullptr,path.data(),DWORD(path.size()));
            check(len && len<path.size(),"Cannot locate executable");
            auto dir=fs::path(path.data()).parent_path();
#else
            auto dir=fs::absolute(argv[0]).parent_path();
#endif
            string code=compile(dir,text);
            Program p(code);
            if(command=="run") {
                VM vm(p);
                vm.interactive=true;
                cout<<vm.run(input.filename().u8string(),text);
            }
            else {
                fs::path out(argv[3]);
                check(!fs::exists(out),"Output already exists");
                ofstream stream(out,ios::binary);
                stream<<code;
                stream.close();
                check(bool(stream),"Cannot write bytecode");
            }
        }
    } catch(const exception& e) {cerr<<"lemon: "<<e.what()<<'\n';return 1;}
    return 0;
}
