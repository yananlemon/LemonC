#include "Graph.h"
#include "Editor.h"

#include "Aero.h"
QString dir(){return QCoreApplication::applicationDirPath();}
QHBoxLayout* row(QVBoxLayout* parent){
    auto h=new QHBoxLayout;h->setContentsMargins(16,9,16,9);h->setSpacing(9);parent->addLayout(h);return h;
}
QVBoxLayout* column(QWidget* w){
    auto v=new QVBoxLayout(w);v->setContentsMargins(0,0,0,0);v->setSpacing(0);return v;
}
QLabel* label(QBoxLayout* h,QString s,QString name="meta"){
    auto l=new QLabel(s);l->setTextFormat(Qt::PlainText);l->setObjectName(name);h->addWidget(l);return l;
}
QPushButton* button(QBoxLayout* h,QString s,std::function<void()> fn){
    auto b=new QPushButton(s);h->addWidget(b);QObject::connect(b,&QPushButton::clicked,b,fn);return b;
}
QPlainTextEdit* viewer(QWidget* p){
    auto v=new QPlainTextEdit(p);v->setReadOnly(true);v->setLineWrapMode(QPlainTextEdit::NoWrap);
    v->document()->setDocumentMargin(16);return v;
}

class Studio:public QWidget{
    Editor *edit=new Editor;
    Graph *graph;
    QTabBar *tabs=new QTabBar,*outputs=new QTabBar;
    QPlainTextEdit *logView=new QPlainTextEdit;
    QPlainTextEdit *inputBox=new QPlainTextEdit;
    QString runInput;
    QStringList logs{"","",""};
    int stage() const {return tabs->tabData(tabs->currentIndex()).toInt();}
    void showLog(){bool input=outputs->currentIndex()==3;inputBox->setVisible(input);logView->setVisible(!input);if(input)return;logView->setPlainText(logs.value(outputs->currentIndex()));}
    void selectStage(int i){for(int j=0;j<6;++j)if(tabs->tabData(j).toInt()==i)tabs->setCurrentIndex(j);}
    QStackedWidget *pages=new QStackedWidget;
    QComboBox *methods=new QComboBox;
    QCheckBox *opt=new QCheckBox("常量折叠");
    QTableWidget *list=new QTableWidget;
    QPlainTextEdit *jvm,*lbc,*asmView,*memory;
    QTableWidget *slotsView=new QTableWidget, *heapView=new QTableWidget, *framesView=new QTableWidget;
    QCheckBox *showTemps=new QCheckBox("显示临时变量");
    QLabel *registers=new QLabel;
    static void setupTable(QTableWidget *table, QStringList headers){
        table->setColumnCount(headers.size());
        table->setHorizontalHeaderLabels(headers);
        table->setEditTriggers(QAbstractItemView::NoEditTriggers);
        table->verticalHeader()->hide();
        table->setAlternatingRowColors(true);
        table->horizontalHeader()->setSectionResizeMode(QHeaderView::ResizeToContents);
        table->horizontalHeader()->setStretchLastSection(true);
    }
    static void addRow(QTableWidget *table, QStringList fields, bool changed=false){
        int row=table->rowCount();
        table->insertRow(row);
        for(int col=0;col<fields.size();++col){
            auto cell=new QTableWidgetItem(fields[col]);
            cell->setToolTip(fields[col]);
            if(changed)cell->setBackground(QColor("#ffe8a1"));
            table->setItem(row,col,cell);
        }
    }
    QSlider *timeline=new QSlider(Qt::Horizontal);
    QLabel *status,*detail,*counter,*filename;
    QPushButton *compile,*play,*up;
    QTimer clock;
    QProcess engine;
    QTemporaryDir temp{QDir::tempPath()+"/LemonStudio-XXXXXX"};
    QString file,compiled;
    Obj result;
    Arr steps;
    QList<Obj> history;
    bool smoke,compiledOpt=true,modified=false;
    Graph *patchGraph=nullptr;
    QString patchFunction;
    int anchor=0;
    Obj diagnosticRange(Obj d) const {
        if(d["stage"]=="RUNTIME"){
            auto pc=QRegularExpression("PC=([0-9]+)").match(d["message"].toString());
            if(pc.hasMatch())for(QJsonValue op:result["vmInstructions"].toArray())
                if(op["pc"].toInt()==pc.captured(1).toInt() && op["startLine"]==d["startLine"])return op.toObject();
        }
        return d;
    }
    QString diagnosticText(Obj d) const {
        QString text=d["message"].toString();
        auto bounds=QRegularExpression("index=(-?[0-9]+), length=([0-9]+)").match(text);
        if(bounds.hasMatch()){
            int size=bounds.captured(2).toInt();
            text+=size?QString("  ·  有效下标 0–%1").arg(size-1):QString("  ·  数组为空");
        }
        return text;
    }
    QTreeWidget *calls=new QTreeWidget;
    static bool pathAt(Obj node,int line,int col,QList<Obj>& path){
        auto at=std::make_pair(line,col);
        if(at<std::make_pair(node["startLine"].toInt(),node["startColumn"].toInt()) ||
           at>=std::make_pair(node["endLine"].toInt(),node["endColumn"].toInt()))return false;
        path<<node;
        for(auto child:node["children"].toArray())if(pathAt(child.toObject(),line,col,path))break;
        return true;
    }
    QString excerpt(Obj o) const {
        if(o["startLine"]==o["endLine"] && o["startColumn"].toInt()>0)
            return graph->source.value(o["startLine"].toInt()-1).mid(o["startColumn"].toInt()-1,o["endColumn"].toInt()-o["startColumn"].toInt());
        return o["label"].toString();
    }
    void describe(Obj o){
        anchor=o["startLine"].toInt();edit->mark(o);
        QStringList parts{o["kind"].toString().section('.',-1),excerpt(o)};
        for(auto child:o["children"].toArray()){
            auto c=child.toObject();QString role=c["edgeLabel"].toString();
            if(role.startsWith("arg["))role=QString("参数 %1").arg(role.section('[',1).section(']',0,0).toInt()+1);
            parts<<role+" "+excerpt(c);
            if(c["folded"].toBool())parts<<c["foldSummary"].toString();
        }
        if(o["folded"].toBool())parts<<o["foldSummary"].toString();
        detail->setText(parts.join("   ·   "));detail->setToolTip(detail->text());
    }
    void inspect(int line,int col){
        if(stage()!=0||pages->currentIndex()!=0||compiled!=edit->toPlainText())return;
        auto roots=result["typedAst"].toObject()["children"].toArray();
        for(int i=0;i<roots.size();++i){
            QList<Obj> path;if(!pathAt(roots[i].toObject(),line,col,path))continue;
            QSignalBlocker block(methods);methods->setCurrentIndex(i);
            auto node=path.last();history=path;
            if(history.size()>1 && !node["kind"].toString().endsWith(".VarDecl"))history.removeLast();
            display();graph->focusNode(node);describe(node);return;
        }
    }
    void compareFold(){
        if(result.empty()||compiled!=edit->toPlainText()||!compile->isEnabled())return;
        int line=anchor?anchor:edit->textCursor().blockNumber()+1;
        QDialog dialog(this);dialog.setWindowTitle(QString("常量折叠对照 · 第 %1 行").arg(line));dialog.resize(900,520);
        auto box=column(&dialog);auto panes=new QSplitter;box->addWidget(panes);
        auto render=[line](QPlainTextEdit *view,Obj data,bool folded){
            QStringList rows{folded?"开启常量折叠":"关闭常量折叠",""};
            std::function<void(Obj,int)> walk=[&](Obj o,int depth){
                if(o["startLine"].toInt()>line||o["endLine"].toInt()<line)return;
                bool match=o["startLine"].toInt()==line;
                if(match)rows<<QString(depth*2,' ')+o["label"].toString();
                for(QJsonValue c:o["children"].toArray())walk(c.toObject(),depth+int(match));
            };
            walk(data["typedAst"].toObject(),0);rows<<"\nLemonVM 指令";
            for(QJsonValue op:data["vmInstructions"].toArray())if(op["startLine"].toInt()==line)rows<<op["text"].toString();
            view->setPlainText(rows.join('\n'));
        };
        auto raw=viewer(panes),fold=viewer(panes);render(compiledOpt?fold:raw,result,compiledOpt);
        auto other=compiledOpt?raw:fold;other->setPlainText("正在生成另一组编译结果…");
        QTemporaryDir work(temp.path()+"/compare-XXXXXX");QFile f(work.filePath("source.lemon"));
        if(!work.isValid()||!f.open(QIODevice::WriteOnly)||f.write(compiled.toUtf8())!=compiled.toUtf8().size()){message("无法创建对照源码",true);return;}
        f.close();if(!writeInput(work))return;QProcess compare;compare.setWorkingDirectory(work.path());
        connect(&compare,&QProcess::finished,&dialog,[&](int code){
            QFile trace(work.filePath("trace.json"));
            if(code||!trace.open(QIODevice::ReadOnly)){other->setPlainText("对照编译失败");return;}
            render(other,QJsonDocument::fromJson(trace.readAll()).object(),!compiledOpt);
        });
        connect(&compare,&QProcess::errorOccurred,&dialog,[&]{other->setPlainText(compare.errorString());});
        compare.start(engine.program(),{"-Xmx512m","-cp",dir()+"/engine.jar;"+dir()+"/jasmin.jar","Bridge",compiledOpt?"false":"true"});
        dialog.exec();if(compare.state()!=QProcess::NotRunning){compare.kill();compare.waitForFinished();}
    }
    void buildCalls(){
        calls->clear();QList<QTreeWidgetItem*> active;
        for(int n=0;n<steps.size();++n){
            auto s=steps[n].toObject();auto frames=s["frames"].toArray();
            while(active.size()>frames.size()){
                auto item=active.takeLast();item->setText(1,s["retVal"].toObject()["value"].toString());
                item->setData(1,Qt::UserRole,n);
            }
            while(active.size()<frames.size()){
                auto f=frames[active.size()].toObject();QStringList args;
                for(QJsonValue v:s["stack"].toArray())if(v["frameFp"]==f["frameIndex"] && v["role"]=="PARAM")args<<v["value"].toString();
                auto item=active.empty()?new QTreeWidgetItem(calls):new QTreeWidgetItem(active.last());
                item->setText(0,f["funcName"].toString()+"("+args.join(", ")+")");item->setData(0,Qt::UserRole,n);active<<item;
            }
        }
        calls->expandToDepth(1);
    }
    QStringList changes(int n) const {
        QStringList lines;if(!n)return lines;
        auto now=steps[n].toObject(),prev=steps[n-1].toObject();const auto old=prev["stack"].toArray();
        for(QJsonValue v:now["stack"].toArray()){
            int i=v["absIndex"].toInt();
            if(i>=0&&i<old.size()&&v["role"]=="LOCAL"&&old[i]["frameFp"]==v["frameFp"]&&old[i]["value"]!=v["value"])
                lines<<v["label"].toString()+"   "+old[i]["value"].toString()+" → "+v["value"].toString();
        }
        QHash<int,Arr> heaps;
        for(QJsonValue h:prev["heap"].toArray())heaps.insert(h["ref"].toInt(),h["elements"].toArray());
        for(QJsonValue h:now["heap"].toArray()){
            const auto before=heaps.value(h["ref"].toInt()),after=h["elements"].toArray();
            for(int j=0;j<qMin(before.size(),after.size());++j)if(before[j]["value"]!=after[j]["value"]){
                QString name="#"+QString::number(h["ref"].toInt());
                for(QJsonValue v:now["stack"].toArray())if(v["role"]=="LOCAL"&&v["arrayRef"].isDouble()&&v["arrayRef"]==h["ref"])name=v["label"].toString().section(' ',1,1);
                lines<<QString("%1[%2]   %3 → %4").arg(name).arg(j).arg(before[j]["value"].toString(),after[j]["value"].toString());
            }
        }
        if(now["retVal"]!=prev["retVal"])lines<<"返回寄存器   "+now["retVal"].toObject()["value"].toString();
        return lines;
    }
    bool discard(){
        return !modified||QMessageBox::question(this,"Lemon Studio","放弃未保存的修改？")==QMessageBox::Yes;
    }
    void closeEvent(QCloseEvent* e) override {if(!discard())e->ignore();}
    void load(QString path){
        if(path.isEmpty()||!discard())return;
        QFile f(path);
        if(!f.open(QIODevice::ReadOnly)){message(f.errorString(),true);return;}
        file=path;edit->setPlainText(QString::fromUtf8(f.readAll()));modified=false;
        filename->setText("源代码 - "+QFileInfo(file).fileName());setWindowTitle("Lemon Studio - ["+QFileInfo(file).fileName()+"]");run();
    }
    void save(){
        auto path=QFileDialog::getSaveFileName(this,"保存源码",QFileInfo(file).fileName(),"LemonC (*.lemon)");
        if(path.isEmpty())return;
        QSaveFile f(path);auto bytes=edit->toPlainText().toUtf8();
        if(!f.open(QIODevice::WriteOnly)||f.write(bytes)!=bytes.size()||!f.commit()){message(f.errorString(),true);return;}
        file=path;modified=false;filename->setText("源代码 - "+QFileInfo(file).fileName());setWindowTitle("Lemon Studio - ["+QFileInfo(file).fileName()+"]");
    }
    void message(QString s,bool error=false){
        if(smoke){QFile log(dir()+"/test.log");if(log.open(QIODevice::Append))log.write((s+" "+temp.path()+"\n").toUtf8());}         logs[0]=s;
        if(error)logs[1]=s;
        outputs->setCurrentIndex(error?1:0);showLog();
        status->setText(error?"编译失败":s.section("    ",0,0));status->setToolTip(s);
    }
    void stop(){clock.stop();play->setText("播放");}
    void invalidate(){
        anchor=0;stop();logs=QStringList{"","",""};pages->setCurrentIndex(4);edit->locate(0);
        message("源码或设置已更新    ·    按 F5 重新编译");
    }
    bool writeInput(const QTemporaryDir& work){
        QFile f(work.filePath("stdin.txt"));auto bytes=runInput.toUtf8();
        if(f.open(QIODevice::WriteOnly)&&f.write(bytes)==bytes.size()&&f.flush())return true;
        message("无法保存本次程序输入",true);return false;
    }
    bool promptDisplayed=false;
    int liveRequests=0;
    void handleInputRequest(){
        while(engine.canReadLine()){
            auto parts=engine.readLine().trimmed().split(' ');
            if(parts.size()==2 && parts[0]=="OUTPUT"){
                logs[2]+=QString::fromUtf8(QByteArray::fromBase64(parts[1]));
                outputs->setCurrentIndex(2);
                showLog();
                continue;
            }
            if(parts.size()!=3 || parts[0]!="READ_INT")continue;
            int line=parts[1].toInt();
            edit->locate(line);
            QInputDialog dialog(this);
            dialog.setWindowTitle("LemonVM 等待输入");
            dialog.setLabelText(QString("第 %1 行 · 第 %2 次 readInt()，请输入整数").arg(line).arg(parts[2].toInt()));
            if(!logs[2].isEmpty()){
                dialog.setLabelText(logs[2].right(240).toHtmlEscaped().replace("\n","<br>")+
                                    "<br><br>"+dialog.labelText());
            }
            dialog.setInputMode(QInputDialog::TextInput);
            auto field=dialog.findChild<QLineEdit*>();
            if(field)field->setValidator(new QIntValidator(INT_MIN,INT_MAX,field));
            if(smoke && QCoreApplication::arguments().contains("--test-finish")){
                promptDisplayed=logs[2]=="Enter count: " && outputs->currentIndex()==2 &&
                                dialog.labelText().contains("Enter count: ");
                QTimer::singleShot(0,&dialog,[&dialog]{dialog.setTextValue("7");dialog.accept();});
            }
            if(smoke && QCoreApplication::arguments().contains("--test-live")){
                QStringList answers{"-7","8","+002"};
                auto value=answers.value(liveRequests++);
                QTimer::singleShot(0,&dialog,[&dialog,value]{dialog.setTextValue(value);dialog.accept();});
            }
            if(dialog.exec()!=QDialog::Accepted){engine.closeWriteChannel();continue;}
            bool valid=false;
            int value=dialog.textValue().toInt(&valid);
            while(!valid){
                if(dialog.exec()!=QDialog::Accepted)break;
                value=dialog.textValue().toInt(&valid);
            }
            if(!valid){engine.closeWriteChannel();continue;}
            engine.write(QByteArray::number(value)+'\n');
        }
    }
    void run(){
        if(engine.state()!=QProcess::NotRunning)return;
        invalidate();result=Obj{};compiled=edit->toPlainText();runInput=inputBox->toPlainText();compiledOpt=opt->isChecked();
        if(!temp.isValid())temp=QTemporaryDir(dir()+"/session-XXXXXX");if(!temp.isValid()){message("无法创建工作目录",true);return;}
        if(!writeInput(temp))return;
        QFile f(temp.filePath("source.lemon"));
        auto bytes=compiled.toUtf8();
        if(!f.open(QIODevice::WriteOnly)||f.write(bytes)!=bytes.size()){message(f.errorString(),true);return;}
        f.close();QFile::remove(temp.filePath("trace.json"));
        compile->setEnabled(false);message("正在分析源码并记录 LemonVM 执行过程…");
        engine.setWorkingDirectory(temp.path());
        engine.setStandardErrorFile(temp.filePath("errors.txt"));engine.start(dir()+"/runtime/bin/java.exe",{"-Xmx512m","-Djava.io.tmpdir="+temp.path(),"-cp",dir()+"/engine.jar;"+dir()+"/jasmin.jar","Bridge",compiledOpt?"true":"false","interactive"});
    }
    void complete(int code){
        compile->setEnabled(true);
        QFile f(temp.filePath("trace.json"));
        if(compiled!=edit->toPlainText()||compiledOpt!=opt->isChecked()){invalidate();return;}
        if(code||!f.open(QIODevice::ReadOnly)){
            QFile err(temp.filePath("errors.txt"));if(err.open(QIODevice::ReadOnly))message("编译进程失败   "+QString::fromLocal8Bit(err.readAll()).left(200),true);else message("编译进程失败",true);return;
        }
        graph->source=compiled.split(QChar(10));result=QJsonDocument::fromJson(f.readAll()).object();
        if(result["vmTrace"].toObject().contains("input"))runInput=result["vmTrace"].toObject()["input"].toString();
        steps=result["vmTrace"].toObject()["steps"].toArray();
        auto ds=result["diagnostics"].toArray();
        if(!ds.empty()||!result["success"].toBool()){
            Obj d=ds.isEmpty()?Obj{}:ds.first().toObject();
            int line=d["startLine"].toInt();edit->mark(diagnosticRange(d));
            message(QString("%1    行 %2    %3").arg(d["stage"].toString("编译失败")).arg(line).arg(diagnosticText(d)),true);
            QStringList errors;
            for(QJsonValue x:ds)errors<<QString("L%1   %2   %3").arg(x["startLine"].toInt()).arg(x["stage"].toString()).arg(diagnosticText(x.toObject()));
            if(!errors.empty()){logs[1]=errors.join("\n");showLog();}
            if(steps.isEmpty()){
                result=Obj{};
                if(smoke && QCoreApplication::arguments().contains("--test-spans"))
                    QTimer::singleShot(0,this,[this]{test();});
                return;
            }
        }else message(QString("编译完成     ·     %1 个词法单元     ·     %2 个函数     ·     %3 帧执行记录     ·     %4")
            .arg(result["tokens"].toArray().size()).arg(result["irFunctions"].toArray().size()).arg(steps.size())
            .arg(result["irVerified"].toBool()?"IR 校验通过":"IR 未验证"));
        logs[2]=result["vmTrace"].toObject()["output"].toString();
        if(ds.empty()){
            logs[0]="正在编译 "+QFileInfo(file).fileName()+" ...\n"+logs[0]+"\n0 个错误";
            const bool finished=result["vmTrace"].toObject()["completed"].toBool();
            logs[0]+=finished?"\n\n运行结束":"\n\n执行记录已停止，程序尚未结束";
            logs[0]+="  ·  程序输出\n";
            logs[0]+=logs[2].isEmpty()?QString("（无标准输出）"):logs[2];
            if(result["vmTrace"].toObject()["traceTruncated"].toBool())
                logs[0]+="\n回放仅保留前 "+QString::number(steps.size()-1)+" 条指令。";
            logs[1]="0 个错误";
        }
        showLog();
        QSignalBlocker block(methods);
        QString prev=methods->currentText();methods->clear();
        for(QJsonValue fn:result["irFunctions"].toArray())methods->addItem(fn["name"].toString());
        methods->setCurrentIndex(qMax(0,methods->findText(prev)));
        jvm->setPlainText(result["jasminText"].toString().isEmpty()?"JVM 汇编生成失败":result["jasminText"].toString());
        lbc->setPlainText(result["lbcText"].toString());
        QStringList lines;
        for(QJsonValue op:result["vmInstructions"].toArray())
            lines<<QString("%1    %2   %3").arg(op["pc"].toInt(),4,10,QChar('0')).arg(op["function"].toString(),-10).arg(op["text"].toString());
        asmView->setPlainText(lines.join('\n'));timeline->setRange(0,qMax(0,int(steps.size()-1)));timeline->setValue(0);
        firstFramePending=true;
        buildCalls();refresh();
        if(!ds.empty())edit->mark(diagnosticRange(ds.first().toObject()));
        if(smoke)QTimer::singleShot(300,this,[this]{test();});
    }
    int inputTestPass=0;
    void test(){
        if(QCoreApplication::arguments().contains("--test-spans")){
            const QStringList statements{"int value=2; value=value+missing;", "char c=123;", "int a[true];"};
            const QStringList expected{"missing","123","true"};
            if(inputTestPass>0){
                const auto selections=edit->extraSelections();
                if(selections.size()!=1 || selections.first().cursor.selectedText()!=expected[inputTestPass-1]){
                    QCoreApplication::exit(10);
                    return;
                }
            }
            if(inputTestPass==statements.size()){QCoreApplication::exit(0);return;}
            edit->setPlainText("class Diagnostic { void main(){ "+statements[inputTestPass++]+" } }");
            run();
            return;
        }
        if(QCoreApplication::arguments().contains("--test-finish")){
            if(inputTestPass++==0){
                edit->setPlainText("class Finish {\n void main(){\n int i;\n int n;\n"
                    " for(i=0;i<3000;i++){}\n printf(\"Enter count: \");\n"
                    " n=readInt();\n printf(\"%d\",n);\n }\n}");
                run();
                return;
            }
            auto trace=result["vmTrace"].toObject();
            bool ok=promptDisplayed && trace["completed"].toBool() &&
                    trace["traceTruncated"].toBool() && steps.size()==2001 && logs[2]=="Enter count: 7";
            if(!steps.isEmpty()){
                int line=steps.first()["startLine"].toInt();
                edit->toggleBreakpoint(edit->document()->findBlockByNumber(line-1));
                continueReplay();
                ok &= timeline->value()==0 && !firstFramePending;
                continueReplay();
                ok &= timeline->value()>0;
            }
            QCoreApplication::exit(ok?0:9);
            return;
        }
        if(QCoreApplication::arguments().contains("--test-live")){
            if(inputTestPass++==0){inputBox->setPlainText("3");load(dir()+"/examples/InputSort.lemon");return;}
            QCoreApplication::exit(liveRequests==3 && logs[2].trimmed()=="-7 2 8"?0:8);
            return;
        }
        if(QCoreApplication::arguments().contains("--test-input")){
            if(inputTestPass==0){
                ++inputTestPass;outputs->setCurrentIndex(3);
                inputBox->setPlainText("5 8 3 9 1 4");load(dir()+"/examples/InputSort.lemon");return;
            }
            if(inputTestPass==1 && logs[2].trimmed()=="1 3 4 8 9"){
                ++inputTestPass;outputs->setCurrentIndex(3);inputBox->setPlainText("3 -7 8 +002");
                compile->click();return;
            }
            QCoreApplication::exit(inputTestPass==2 && logs[2].trimmed()=="-7 2 8" && outputs->currentIndex()==0?0:7);
            return;
        }
        bool ok=result["success"].toBool()&&!jvm->toPlainText().isEmpty()&&steps.size()>1;
        ok &= outputs->currentIndex()==0 && logView->toPlainText().contains("count=20, fib=3");
        inspect(16,graph->source.value(15).indexOf("fib")+1);
        ok &= anchor==16 && !edit->extraSelections().isEmpty() && !edit->extraSelections().first().cursor.selectedText().isEmpty();
        ok &= calls->findItems("fib(4)",Qt::MatchExactly|Qt::MatchRecursive,0).size()>0;
        bool arrayChange=false;for(int n=1;n<steps.size();++n)arrayChange|=changes(n).join(" ").contains("values[3]");
        ok &= arrayChange;
        auto triggerKey=[this](QKeySequence key){
            for(auto action:findChildren<QAction*>()){
                if(action->shortcut()==key){action->trigger();return true;}
            }
            return false;
        };
        int caller=0;
        while(caller<steps.size() && steps.at(caller)["startLine"].toInt()!=16)++caller;
        ok &= caller<steps.size();
        timeline->setValue(caller);
        ok &= triggerKey(QKeySequence(Qt::Key_F11));
        auto current=[this]{return steps.at(timeline->value()).toObject();};
        ok &= current()["startLine"].toInt()==3 && current()["frames"].toArray().size()==2;
        ok &= triggerKey(QKeySequence(Qt::SHIFT|Qt::Key_F11));
        ok &= current()["startLine"].toInt()==16 && current()["frames"].toArray().size()==1;
        timeline->setValue(caller);
        ok &= triggerKey(QKeySequence(Qt::Key_F10));
        ok &= current()["startLine"].toInt()==15 && current()["frames"].toArray().size()==1;
        edit->setTextCursor(QTextCursor(edit->document()->findBlockByNumber(14)));
        ok &= triggerKey(QKeySequence(Qt::Key_F9)) && edit->hasBreakpoint(15);
        timeline->setValue(0);
        ok &= triggerKey(QKeySequence(Qt::CTRL|Qt::Key_F5));
        int firstHit=timeline->value();
        ok &= current()["startLine"].toInt()==15;
        ok &= triggerKey(QKeySequence(Qt::CTRL|Qt::Key_F5));
        ok &= timeline->value()>firstHit+1 && current()["startLine"].toInt()==15;
        ok &= triggerKey(QKeySequence(Qt::Key_F9)) && !edit->hasBreakpoint(15);
        ok &= triggerKey(QKeySequence(Qt::CTRL|Qt::Key_F5)) && timeline->value()==timeline->maximum();
        for(int i=0;i<6;i++){
            selectStage(i);
            if(i==2||i==3)ok&=list->rowCount()>0;
            if(i==5){timeline->setValue(steps.size()-1);ok&=memory->toPlainText().contains("fib=3");}
                        QApplication::processEvents();
            auto shot=grab();
            if(i<2){
                if(auto gl=qobject_cast<QOpenGLWidget*>(graph->viewport())){
                    graph->viewport()->repaint();QApplication::processEvents();auto frame=gl->grabFramebuffer();
                    ok&=!frame.isNull()&&gl->isValid()&&frame.pixelColor(10,10).lightness()>120;
                    QPainter painter(&shot);
                    painter.drawImage(gl->mapTo(this,QPoint()),frame);
                    if(i==0)frame.save(dir()+"/frame.png");
                }
            }
            ok&=shot.save(dir()+QString("/test-%1.png").arg(i));
        }
        QCoreApplication::exit(ok?0:3);
    }
    void refresh(){
        if(!compile->isEnabled()||result.empty()||compiled!=edit->toPlainText()||compiledOpt!=opt->isChecked())return;
        stop();history.clear();int tab=stage();
        if(tab<2){
            pages->setCurrentIndex(0);
            auto a=tab==0?result["typedAst"].toObject()["children"].toArray():result["irFunctions"].toArray();
            if(methods->currentIndex()<0||methods->currentIndex()>=a.size())return;
            history<<a.at(methods->currentIndex()).toObject();display();if(tab==1&&anchor)graph->focusLine(anchor);
        }else if(tab<4){
            pages->setCurrentIndex(1);patchFunction.clear();patchGraph->setVisible(tab==3);QSignalBlocker tableBlock(list);list->clear();
            bool tok=tab==2;Arr entries=result[tok?"tokens":"backpatchTrace"].toArray();
            list->setHorizontalHeaderLabels({tok?"行 / 列":"步骤","类别",tok?"源码":"回填操作"});
            list->setRowCount(entries.size());
            QHash<QString,int> patchLines;QHash<QString,QString> patchBlocks;int i=0;
            for(QJsonValue entry:entries){
                auto v=entry.toObject();int line=v["startLine"].toInt();
                if(!tok)line=QRegularExpression("@(\\d+):").match(v["text"].toString()).captured(1).toInt();
                if(!tok){
                    QString text=v["text"].toString();
                    auto id=QRegularExpression("\\bL[0-9]+").match(text).captured();
                    auto key=text.section(':',0,0)+"/"+id;
                    if(line)patchLines.insert(key,line);else line=patchLines.value(key);
                    auto blockName=QRegularExpression(R"(\[([^# ]+)#)").match(text).captured(1);
                    if(!blockName.isEmpty())patchBlocks[key]=blockName;
                }
                auto item=new QTableWidgetItem(tok?QString("%1  /  %2").arg(line).arg(v["startColumn"].toInt()):QString::number(i+1));
                if(!tok){
                    QString text=v["text"].toString(),func=text.section(':',0,0);
                    QString id=QRegularExpression("\\bL[0-9]+").match(text).captured();
                    item->setData(Qt::UserRole+1,func);
                    if(v["kind"]=="BACKPATCH")item->setData(Qt::UserRole+2,patchBlocks.value(func+"/"+id)+" → "+text.section(" -> ",1).trimmed());
                }
                item->setData(Qt::UserRole,line);list->setItem(i,0,item);
                list->setItem(i,1,new QTableWidgetItem(v["kind"].toString()));
                auto text=new QTableWidgetItem(v[tok?"lexeme":"text"].toString());text->setToolTip(text->text());list->setItem(i++,2,text);
            }
            list->resizeColumnToContents(2);
            for(int r=0;anchor && r<list->rowCount();++r)if(list->item(r,0)->data(Qt::UserRole).toInt()==anchor){list->selectRow(r);list->scrollToItem(list->item(r,0));break;}
            if(tab==3 && list->rowCount()){
                if(list->currentRow()<0)list->selectRow(0);
                showPatch(list->currentRow());
            }
        }else if(tab==4)pages->setCurrentIndex(2);
        else{pages->setCurrentIndex(3);step(timeline->value());}
    }
    void showPatch(int r){
        if(stage()!=3||r<0)return;
        auto item=list->item(r,0);if(!item)return;
        QString fn=item->data(Qt::UserRole+1).toString();
        if(fn!=patchFunction){
            for(QJsonValue o:result["irFunctions"].toArray())if(o["name"]==fn){patchGraph->showGraph(o.toObject(),true);break;}
            patchFunction=fn;
        }
        int line=item->data(Qt::UserRole).toInt();
        if(line){anchor=line;patchGraph->focusLine(line);edit->locate(line);}
        patchGraph->focusRoute(item->data(Qt::UserRole+2).toString());
    }
    void display(){
        bool cfg=stage()==1;
        up->setVisible(!cfg);up->setEnabled(history.size()>1);
        auto o=history.last();graph->showGraph(o,cfg);
        detail->setText(cfg?"控制流    /    箭头表示跳转方向":"双击节点深入子树    ·    拖动画布平移    ·    滚轮缩放");
        edit->locate(cfg&&anchor?anchor:o["startLine"].toInt());
    }
    bool firstFramePending=true;
    bool hitsBreakpoint(int index) const{
        QJsonValue next=steps.at(index);
        int line=next["startLine"].toInt();
        if(line<=0 || !edit->hasBreakpoint(line))return false;
        if(index==0)return true;
        QJsonValue previous=steps.at(index-1);
        return previous["startLine"]!=next["startLine"] ||
               previous["fp"]!=next["fp"] ||
               next["pc"].toInt()<=previous["pc"].toInt();
    }
    void continueReplay(){
        if(steps.isEmpty() || result.isEmpty() || !compile->isEnabled() ||
           compiled!=edit->toPlainText() || compiledOpt!=opt->isChecked())return;
        stop();
        selectStage(5);
        if(timeline->value()==0 && firstFramePending){
            firstFramePending=false;
            if(hitsBreakpoint(0))return;
        }
        for(int index=timeline->value()+1;index<steps.size();++index){
            if(hitsBreakpoint(index)){timeline->setValue(index);return;}
        }
        timeline->setValue(timeline->maximum());
    }
    enum class SourceStep { Over, Into, Out };
    void advanceSource(SourceStep mode){
        if(steps.isEmpty() || result.isEmpty() || !compile->isEnabled() ||
           compiled!=edit->toPlainText() || compiledOpt!=opt->isChecked())return;
        stop();
        selectStage(5);
        const int start=timeline->value();
        const QJsonValue initial=steps.at(start);
        const int depth=initial["frames"].toArray().size();
        const int line=initial["startLine"].toInt();
        QSet<int> visited;
        visited.insert(initial["pc"].toInt());
        for(int i=start+1;i<steps.size();++i){
            const QJsonValue next=steps.at(i);
            const int nextLine=next["startLine"].toInt();
            const int nextDepth=next["frames"].toArray().size();
            if(nextLine<=0)continue;
            bool stopHere=nextDepth<depth;
            if(mode==SourceStep::Into && nextDepth>depth)stopHere=true;
            if(mode!=SourceStep::Out && nextDepth==depth){
                const int pc=next["pc"].toInt();
                stopHere=nextLine!=line || visited.contains(pc);
                visited.insert(pc);
            }
            if(stopHere){timeline->setValue(i);return;}
        }
        timeline->setValue(timeline->maximum());
    }
    void step(int n){
        if(n<0||n>=steps.size())return;
        auto s=steps[n].toObject();edit->locate(s["startLine"].toInt());
        counter->setText(QString("%1 / %2").arg(n+1).arg(steps.size()));
        auto b=asmView->document()->findBlockByNumber(s["pc"].toInt());
        QTextEdit::ExtraSelection sel;sel.cursor=QTextCursor(b);
        sel.format.setBackground(QColor("#D6F3E6"));sel.format.setProperty(QTextFormat::FullWidthSelection,true);
        if(b.isValid()){asmView->setTextCursor(sel.cursor);asmView->centerCursor();asmView->setExtraSelections({sel});}
        else {asmView->setExtraSelections({});asmView->moveCursor(QTextCursor::End);}
        registers->setText(QString("PC %1      FP %2      SP %3").arg(s["pc"].toInt()).arg(s["fp"].toInt()).arg(s["sp"].toInt()));
        const Obj previous=n>0?steps[n-1].toObject():Obj{};
        QHash<int,Obj> oldSlots;
        for(QJsonValue value:previous["stack"].toArray())
            oldSlots.insert(value["absIndex"].toInt(),value.toObject());
        slotsView->setRowCount(0);
        for(QJsonValue value:s["stack"].toArray()){
            const QString name=value["label"].toString();
            if(!showTemps->isChecked() && name.startsWith("temp "))continue;
            const int index=value["absIndex"].toInt();
            auto old=oldSlots.value(index);
            addRow(slotsView,{QString::number(index),name,value["value"].toString()},
                   n>0 && (old["label"]!=value["label"] || old["value"]!=value["value"]));
        }
        framesView->setRowCount(0);
        for(QJsonValue frame:s["frames"].toArray())
            addRow(framesView,{frame["funcName"].toString(),QString::number(frame["frameIndex"].toInt())});
        QHash<int,Arr> oldHeap;
        for(QJsonValue array:previous["heap"].toArray())oldHeap.insert(array["ref"].toInt(),array["elements"].toArray());
        heapView->setRowCount(0);
        for(QJsonValue array:s["heap"].toArray()){
            int ref=array["ref"].toInt(), index=0;
            auto old=oldHeap.value(ref);
            for(QJsonValue element:array["elements"].toArray()){
                addRow(heapView,{QString("#%1").arg(ref),QString::number(index),element["value"].toString()},
                       n>0 && (index>=old.size() || old[index]!=element));
                ++index;
            }
        }
        auto delta=changes(n);
        memory->setPlainText(s["event"].toString()+"\n\n本步变化\n"+
            (delta.isEmpty()?QString("无"):delta.join('\n'))+"\n\n程序输出\n"+s["stdout"].toString());
        if(n==timeline->maximum())stop();
    }
public:
    Studio(bool gl,bool check):smoke(check){
        setWindowTitle("Lemon Studio   /   LemonC");resize(1480,920);setMinimumSize(960,600);
        setObjectName("studio");setWindowIcon(glyph("lemon"));
        auto v=column(this);
        auto bar=new QMenuBar;v->addWidget(bar);
        auto fm=bar->addMenu("文件(&F)"),em=bar->addMenu("编辑(&E)"),vmMenu=bar->addMenu("查看(&V)"),bm=bar->addMenu("编译(&B)"),dm=bar->addMenu("调试(&D)"),wm=bar->addMenu("窗口(&W)"),help=bar->addMenu("帮助(&H)");
        auto h=band(v,"tools");
        auto tool=[&](QString symbol,QString text,std::function<void()> fn,QMenu* menu, QKeySequence key={}){
            auto b=button(h,symbol=="run"?text:"",fn);
            b->setIcon(glyph(symbol));b->setIconSize({21,21});b->setToolTip(text+"   "+key.toString());
            auto a=menu->addAction(b->icon(),text);a->setShortcut(key);connect(a,&QAction::triggered,b,&QPushButton::click);
            return b;
        };
        tool("doc","新建",[this]{if(discard()){file="Untitled.lemon";filename->setText("源代码 - "+file);setWindowTitle("Lemon Studio - ["+file+"]");edit->clear();modified=false;edit->setFocus();}},fm,QKeySequence::New);
        tool("open","打开",[this]{load(QFileDialog::getOpenFileName(this,"打开源码",dir()+"/examples","LemonC (*.lemon)"));},fm,QKeySequence::Open);
        tool("save","另存为",[this]{save();},fm,QKeySequence::Save);
        fm->addAction("退出",this,&QWidget::close);
        auto sep=[&]{auto l=new QFrame;l->setFrameShape(QFrame::VLine);l->setFrameShadow(QFrame::Sunken);h->addWidget(l);};
        sep();tool("✂","剪切",[this]{edit->cut();},em);tool("▣","复制",[this]{edit->copy();},em);
        tool("▤","粘贴",[this]{edit->paste();},em);sep();
        tool("↶","撤销",[this]{edit->undo();},em);tool("↷","重做",[this]{edit->redo();},em);sep();
        compile=tool("run","编译运行",[this]{run();},bm,QKeySequence(Qt::Key_F5));
        sep();
        tool("Ⅱ","暂停",[this]{stop();},dm);
        tool("■","停止回放",[this]{stop();firstFramePending=true;timeline->setValue(0);},dm);
        dm->addAction("设置或取消当前行断点",this,[this]{edit->toggleBreakpoint(edit->textCursor().block());},QKeySequence(Qt::Key_F9));
        dm->addAction("继续到下一断点",this,[this]{continueReplay();},QKeySequence(Qt::CTRL|Qt::Key_F5));
        tool("➜","逐过程（跳过调用）",[this]{advanceSource(SourceStep::Over);},dm,QKeySequence(Qt::Key_F10));
        tool("↘","逐语句（进入调用）",[this]{advanceSource(SourceStep::Into);},dm,QKeySequence(Qt::Key_F11));
        tool("↗","跳出当前函数",[this]{advanceSource(SourceStep::Out);},dm,QKeySequence(Qt::SHIFT|Qt::Key_F11));
        h->addStretch();button(h,"折叠对照",[this]{compareFold();});h->addWidget(opt);opt->setChecked(true);
        auto nav=band(v,"tools");nav->setContentsMargins(5,0,0,0);
        tabs->setExpanding(false);tabs->setDrawBase(false);nav->addWidget(tabs);nav->addStretch();
        QStringList names{"语法树","控制流","词法分析","回填","双后端","执行回放"};
        for(int i:{2,0,1,3,4,5}){
            tabs->setTabData(tabs->addTab(names[i]),i);
            vmMenu->addAction(names[i],this,[this,i]{selectStage(i);});
        }
        selectStage(0);
        auto vertical=new QSplitter(Qt::Vertical);vertical->setChildrenCollapsible(false);vertical->setHandleWidth(5);
        v->addWidget(vertical,1);vertical->setContentsMargins(5,5,5,3);
        auto split=new QSplitter;split->setHandleWidth(5);split->setChildrenCollapsible(false);vertical->addWidget(split);
        auto left=new QWidget;auto right=new QWidget;split->addWidget(left);split->addWidget(right);
        auto lv=column(left);auto lh=band(lv,"header");
        label(lh,"")->setPixmap(glyph("doc").pixmap(20,20));filename=label(lh,"");lh->addStretch();
        edit->document()->setDocumentMargin(9);lv->addWidget(edit,1);
        auto rv=column(right);rv->addWidget(pages,1);
        auto canvas=new QWidget;pages->addWidget(canvas);auto cv=column(canvas);auto ch=band(cv,"header");
        label(ch,"")->setPixmap(glyph("tree").pixmap(20,20));auto title=label(ch,"抽象语法树");ch->addStretch();
        connect(tabs,&QTabBar::currentChanged,this,[=]{title->setText(stage()==1?"控制流图":"抽象语法树");});
        methods->setMinimumWidth(160);ch->addWidget(methods);
        up=button(ch,"上层",[this]{if(history.size()>1){history.removeLast();display();}});
        ch->addStretch();button(ch,"+",[this]{graph->zoom(1.25);});button(ch,"−",[this]{graph->zoom(.8);});
        button(ch,"原大",[this]{graph->resetTransform();});button(ch,"适合窗口",[this]{graph->fit(false);});
        graph=new Graph(gl);cv->addWidget(graph,1);detail=label(cv,"");detail->setStyleSheet("background:#e4edf9;padding:4px 9px;font-size:12px;");
        detail->setSizePolicy(QSizePolicy::Ignored,QSizePolicy::Preferred);
        graph->pick=[this](Obj o,bool dive){
            if(dive&&!o["children"].toArray().empty()){history<<o;display();return;}
            describe(o);
        };
        edit->inspect=[this](int l,int c){inspect(l,c);};
        detail->setWordWrap(true);detail->setMaximumHeight(80);
        auto tablePage=new QWidget;pages->addWidget(tablePage);auto tv=column(tablePage);auto th=row(tv);
        auto advance=[this](int delta){
            int r=qBound(0,list->currentRow()+delta,qMax(0,list->rowCount()-1));
            if(auto item=list->item(r,0)){list->selectRow(r);anchor=item->data(Qt::UserRole).toInt();if(anchor)edit->locate(anchor);}
        };
        button(th,"上一步",[advance]{advance(-1);});button(th,"下一步",[advance]{advance(1);});
        button(th,"查看控制流",[this]{if(auto item=list->item(list->currentRow(),2)){int m=methods->findText(item->text().section(':',0,0));if(m>=0){QSignalBlocker block(methods);methods->setCurrentIndex(m);}}selectStage(1);});th->addStretch();auto patchSplit=new QSplitter(Qt::Vertical);tv->addWidget(patchSplit);patchSplit->addWidget(list);
        patchGraph=new Graph(false);patchGraph->pick=[this](Obj o,bool){anchor=o["startLine"].toInt();edit->locate(anchor);};
        patchSplit->addWidget(patchGraph);patchSplit->setSizes({220,360});
        connect(list,&QTableWidget::currentCellChanged,this,[this](int r,int,int,int){showPatch(r);});
        list->setColumnCount(3);list->setColumnWidth(1,155);
        list->verticalHeader()->hide();list->setShowGrid(false);list->setAlternatingRowColors(true);
        list->horizontalHeader()->setStretchLastSection(true);list->setSelectionBehavior(QAbstractItemView::SelectRows);
        list->setEditTriggers(QAbstractItemView::NoEditTriggers);
        connect(list,&QTableWidget::cellClicked,this,[this](int r,int){anchor=list->item(r,0)->data(Qt::UserRole).toInt();edit->locate(anchor);});
        auto dual=new QSplitter;pages->addWidget(dual);
        for(int i=0;i<2;i++){
            auto pane=new QWidget;dual->addWidget(pane);auto pv=column(pane);
            label(row(pv),i?"LemonVM    /    .lbc":"JVM    /    Jasmin");
            auto view=viewer(pane);pv->addWidget(view);if(i)lbc=view;else jvm=view;
        }
        auto vm=new QWidget;pages->addWidget(vm);auto vv=column(vm);auto controls=row(vv);
        button(controls,"复位",[this]{stop();firstFramePending=true;timeline->setValue(0);});
        button(controls,"上一条指令",[this]{stop();timeline->setValue(timeline->value()-1);});
        play=button(controls,"播放",[this]{
            if(clock.isActive()){stop();return;}
            if(timeline->value()==timeline->maximum())timeline->setValue(0);
            if(timeline->value()==0 && firstFramePending){
                firstFramePending=false;
                if(hitsBreakpoint(0))return;
            }
            play->setText("暂停");clock.start(160);
        });
        button(controls,"下一条指令",[this]{stop();timeline->setValue(timeline->value()+1);});
        controls->addWidget(timeline,1);counter=label(controls,"");counter->setMinimumWidth(92);
        auto vmSplit=new QSplitter;vv->addWidget(vmSplit,1);
        calls->setHeaderLabels({"调用 · 点击跳至进入","返回值"});auto instructionTabs=new QTabWidget;vmSplit->addWidget(instructionTabs);
        calls->setIndentation(14);
        calls->header()->setStretchLastSection(false);
        calls->header()->setSectionResizeMode(QHeaderView::ResizeToContents);
        instructionTabs->addTab(calls,"调用树");
        connect(calls,&QTreeWidget::itemClicked,this,[this](QTreeWidgetItem* item,int col){
            auto where=item->data(col,Qt::UserRole);if(where.isValid()){stop();timeline->setValue(where.toInt());}
        });
        asmView=viewer(nullptr);instructionTabs->insertTab(0,asmView,"执行指令");instructionTabs->setCurrentIndex(0);
        auto statePanel=new QWidget;vmSplit->addWidget(statePanel);
        auto inspector=column(statePanel);inspector->addWidget(registers);
        registers->setMargin(6);
        auto state=new QTabWidget;inspector->addWidget(state);
        auto locals=new QWidget;auto layout=column(locals);layout->addWidget(showTemps);layout->addWidget(slotsView);
        setupTable(slotsView,{"槽位","名称","当前值"});setupTable(heapView,{"数组","下标","当前值"});
        setupTable(framesView,{"函数","帧指针"});
        state->addTab(locals,"栈槽");state->addTab(heapView,"堆数组");state->addTab(framesView,"调用栈");
        memory=viewer(nullptr);memory->setObjectName("memory");state->addTab(memory,"事件与输出");
        connect(showTemps,&QCheckBox::toggled,this,[this]{step(timeline->value());});
        vmSplit->setSizes({500,420});
        for(auto w:{vm,dual->widget(0),dual->widget(1)})w->setStyleSheet("QWidget {background:#e2ebf7;} QPlainTextEdit {background:white;}");auto empty=new QLabel("按 F5 编译并查看结果");empty->setStyleSheet("background:white;");empty->setAlignment(Qt::AlignCenter);pages->addWidget(empty);
        auto bottom=new QWidget;vertical->addWidget(bottom);auto bv=column(bottom);
        outputs->setObjectName("outputs");outputs->setExpanding(false);outputs->setDrawBase(false);
        outputs->addTab(glyph("doc"),"编译输出");outputs->addTab(style()->standardIcon(QStyle::SP_MessageBoxCritical),"错误列表");outputs->addTab(style()->standardIcon(QStyle::SP_ComputerIcon),"程序输出");
        outputs->addTab("程序输入");
        inputBox->setPlaceholderText("输入空格或换行分隔的整数，再按 F5 运行");
        bv->addWidget(outputs);bv->addWidget(inputBox,1);inputBox->hide();bv->addWidget(logView,1);logView->setObjectName("output");logView->setReadOnly(true);
        connect(logView,&QPlainTextEdit::cursorPositionChanged,this,[this]{
            if(!outputs||outputs->currentIndex()!=1||compiled!=edit->toPlainText())return;
            auto ds=result["diagnostics"].toArray();int i=logView->textCursor().blockNumber();
            if(i>=0&&i<ds.size())edit->mark(diagnosticRange(ds.at(i).toObject()));
        });
        connect(outputs,&QTabBar::currentChanged,this,[this]{showLog();});
        auto foot=band(v,"foot");status=label(foot,"就绪","state");foot->addStretch();auto pos=label(foot,"Ln 1, Col 1");label(foot,"    |    INS    |    UTF-8    ");
        connect(edit,&QPlainTextEdit::cursorPositionChanged,this,[=]{auto c=edit->textCursor();pos->setText(QString("Ln %1, Col %2").arg(c.blockNumber()+1).arg(c.positionInBlock()+1));});
        wm->addAction("显示 / 隐藏源代码",this,[left]{left->setVisible(left->isHidden());});
        wm->addAction("显示 / 隐藏输出",this,[bottom]{bottom->setVisible(bottom->isHidden());});
        wm->addAction("还原布局",this,[=]{left->show();bottom->show();split->setSizes({515,965});vertical->setSizes({620,142});});
        help->addAction("关于 Lemon Studio",this,[this]{QMessageBox::about(this,"Lemon Studio","LemonC 编译过程可视化\nF5 编译运行    F10 单步执行\n双击节点展开子树，滚轮缩放，拖动平移。");});
        split->setSizes({515,965});vertical->setSizes({620,142});
        connect(&clock,&QTimer::timeout,this,[this]{timeline->setValue(timeline->value()+1);if(!steps.isEmpty() && hitsBreakpoint(timeline->value()))stop();});
        connect(timeline,&QSlider::valueChanged,this,[this](int n){firstFramePending=(n==0);step(n);});
        connect(timeline,&QSlider::sliderPressed,this,[this]{stop();});
        connect(methods,&QComboBox::currentIndexChanged,this,[this]{refresh();});
        connect(tabs,&QTabBar::currentChanged,this,[this]{refresh();});
        connect(edit,&QPlainTextEdit::textChanged,this,[this]{modified=true;invalidate();});
        connect(opt,&QCheckBox::toggled,this,[this]{invalidate();});
        connect(&engine,&QProcess::readyReadStandardOutput,this,[this]{handleInputRequest();});
        connect(&engine,&QProcess::finished,this,[this](int code){complete(code);});
        connect(&engine,&QProcess::errorOccurred,this,[this](auto){compile->setEnabled(true);message(engine.errorString(),true);});
        QTimer::singleShot(0,this,[this]{load(dir()+"/Orbit.lemon");});
    }
    ~Studio(){engine.disconnect(this);if(engine.state()!=QProcess::NotRunning){engine.kill();engine.waitForFinished();}}
};
int main(int argc,char**argv){
    QSurfaceFormat format;format.setSamples(4);QSurfaceFormat::setDefaultFormat(format);QApplication app(argc,argv);app.setStyle("Fusion");app.setStyleSheet(theme);
    bool smoke=app.arguments().contains("--test");
    QOpenGLContext probe;
    bool gl=!app.arguments().contains("--raster")&&probe.create()&&probe.format().majorVersion()>=2;
    Studio window(gl,smoke);window.show();
    if(smoke)QTimer::singleShot(25000,[]{QCoreApplication::exit(5);});
    return app.exec();
}



