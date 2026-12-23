#include "Graph.h"
#include "Editor.h"
#include "RuntimeViews.h"
#include "IrPanel.h"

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
    IrPanel *irPanel=new IrPanel;
    Graph *graph;
    QTabBar *tabs=new QTabBar,*outputs=new QTabBar;
    QPlainTextEdit *logView=new QPlainTextEdit;
    QPlainTextEdit *inputBox=new QPlainTextEdit;
    QString runInput;
    QStringList logs{"","",""};
    int stage() const {return tabs->tabData(tabs->currentIndex()).toInt();}
    void showLog(){bool input=outputs->currentIndex()==3;inputBox->setVisible(input);logView->setVisible(!input);if(input)return;logView->setPlainText(logs.value(outputs->currentIndex()));}
    void selectStage(int i){for(int j=0;j<tabs->count();++j)if(tabs->tabData(j).toInt()==i)tabs->setCurrentIndex(j);}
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
    QProcess engine,checker;
    const bool nativeOnly=!QFileInfo::exists(dir()+"/runtime/bin/java.exe") || !QFileInfo::exists(dir()+"/engine.jar");
    bool nativeActive=false;
    QByteArray nativeOutput;
    QPushButton *nativeButton=nullptr;
    int nativePass=0;
    QTimer debounce;
    int revision=0,checking=-1;

    void checkSource(){
        if(nativeOnly)return;
        if(engine.state()!=QProcess::NotRunning || checker.state()!=QProcess::NotRunning){
            debounce.start();return;
        }
        checking=revision;
        checker.start(dir()+"/runtime/bin/java.exe",{"-Xmx192m","-cp",dir()+"/engine.jar;"+dir()+"/jasmin.jar","Bridge","check"});
        checker.write(edit->toPlainText().toUtf8());
        checker.closeWriteChannel();
    }

    void checked(int code){
        auto doc=QJsonDocument::fromJson(checker.readAllStandardOutput());
        checker.readAllStandardError();
        if(checking!=revision)return;
        if(code || !doc.isObject()){status->setText("实时检查失败，请按 F5 编译");return;}
        auto errors=doc.object()["diagnostics"].toArray();
        edit->underlineErrors(errors);
        QStringList rows;
        for(auto entry:errors){
            auto d=entry.toObject();
            rows<<QString("L%1:%2  %3").arg(d["startLine"].toInt()).arg(d["startColumn"].toInt()).arg(diagnosticText(d));
        }
        logs[1]=rows.isEmpty()?"0 个错误":rows.join("\\n");
        logs[0]=rows.isEmpty()?"代码检查通过，按 F5 运行":logs[1];
        status->setText(rows.isEmpty()?"检查通过":QString("检查发现 %1 个错误").arg(rows.size()));
        status->setToolTip(logs[0]);showLog();
        if(smoke && QCoreApplication::arguments().contains("--test-editor")){
            if(!rows.empty() && !edit->extraSelections().empty() && edit->textCursor().position()==0){
                edit->setPlainText("class Valid {void main(){String s=readLine();}}");
            }else QCoreApplication::exit(rows.empty() && edit->toPlainText().startsWith("class Valid")?0:15);
        }
    }
    QTemporaryDir temp{QDir::tempPath()+"/LemonStudio-XXXXXX"};
    QString file,compiled;
    Obj result;
    Arr steps;
    QList<Obj> history;
    bool smoke,compiledOpt=true,modified=false;
    Graph *patchGraph=nullptr;
    QString patchFunction;
    int anchor=0,anchorColumn=1;
    bool linking=false;
    QLabel *location=new QLabel;
    void setAnchor(int line,int column=1){
        anchor=line;anchorColumn=qMax(1,column);
        location->setText(line>0?QString("源码  L%1 · C%2").arg(line).arg(anchorColumn):"点击源码联动");
        if(line>0 && !result.empty()){
            auto roots=result["typedAst"].toObject()["children"].toArray();
            for(int i=0;i<roots.size();++i){
                auto root=roots.at(i).toObject();
                if(line<root["startLine"].toInt()||line>root["endLine"].toInt())continue;
                QSignalBlocker guard(methods);methods->setCurrentIndex(i);break;
            }
        }
    }
    bool matches(Obj span) const{
        if(span["startLine"].toInt()!=anchor)return false;
        return span["startColumn"].toInt()<=anchorColumn &&
            (span["endLine"].toInt()>anchor || span["endColumn"].toInt()>anchorColumn);
    }
    int highlightCode(QPlainTextEdit *view,QString key){
        QSignalBlocker guard(view);
        QList<QTextEdit::ExtraSelection> marks;
        int focus=-1;
        for(QJsonValue value:result[key].toArray()){
            auto span=value.toObject();
            if(!anchor || span["startLine"].toInt()!=anchor)continue;
            auto block=view->document()->findBlockByNumber(span["row"].toInt()-1);
            if(!block.isValid())continue;
            QTextEdit::ExtraSelection sel;sel.cursor=QTextCursor(block);
            bool exact=matches(span);
            if(exact && focus<0)focus=marks.size();
            sel.format.setBackground(QColor(exact?"#ffdf99":"#d8eafe"));
            sel.format.setProperty(QTextFormat::FullWidthSelection,true);
            marks<<sel;
        }
        view->setExtraSelections(marks);
        if(!marks.empty()){
            view->setTextCursor(marks[qMax(0,focus)].cursor);view->centerCursor();
        }
        return marks.size();
    }
    void linkCode(){
        int a=highlightCode(jvm,"jvmLines"),b=highlightCode(lbc,"lbcLines");
        if(anchor)status->setText(QString("L%1    JVM %2 行    LemonVM %3 条指令").arg(anchor).arg(a).arg(b));
    }
    void reverseCode(QPlainTextEdit *view,QString key){
        if(stage()!=4 || result.empty() || !view->hasFocus() || compiled!=edit->toPlainText())return;
        for(QJsonValue value:result[key].toArray()){
            auto span=value.toObject();
            if(span["row"].toInt()!=view->textCursor().blockNumber()+1 || span["startLine"].toInt()<1)continue;
            setAnchor(span["startLine"].toInt(),span["startColumn"].toInt());
            edit->mark(span);
            highlightCode(view==jvm?lbc:jvm,view==jvm?"lbcLines":"jvmLines");
            return;
        }
    }
    void seekLine(bool next=false){
        if(steps.isEmpty() || !anchor || paused)return;
        QList<int> hits;int previous=-1;
        for(int n=0;n<steps.size();n++){
            auto frame=steps.at(n).toObject();
            if(frame["startLine"].toInt()!=anchor){previous=-1;continue;}
            int pc=frame["pc"].toInt();
            if(previous<0 || pc<=previous)hits<<n;
            previous=pc;
        }
        if(hits.isEmpty()){
            status->setText(QString("L%1 在保留的执行记录中没有对应帧").arg(anchor));
            edit->locate(anchor);return;
        }
        int target=hits.first();
        if(next){for(int n:hits)if(n>timeline->value()){target=n;break;}}
        else if(steps.at(timeline->value())["startLine"].toInt()==anchor)target=timeline->value();
        QScopedValueRollback<bool> lock(linking,true);
        timeline->setValue(target);step(target);
        status->setText(QString("L%1    回放命中 %2 次").arg(anchor).arg(hits.size()));
    }
    void sourcePicked(int line,int col){
        if((!paused && !compile->isEnabled()) || result.empty() || compiled!=edit->toPlainText())return;
        setAnchor(line,col);
        edit->locate(line);
        if(stage()==0)inspect(line,col);
        else refresh();
    }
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
        setAnchor(o["startLine"].toInt(),o["startColumn"].toInt());edit->mark(o);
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
        if(col<=1 && line>0){
            auto text=graph->source.value(line-1);
            int first=text.indexOf(QRegularExpression("\\S"));
            if(first>=0)col=first+1;
        }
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
    ArrayPanel *arrayPanel=new ArrayPanel;
    CallDiagram *diagram=new CallDiagram;
    QTabWidget *instructionTabs=new QTabWidget,*state=new QTabWidget;
    void buildCalls(){
        arrayPanel->resetTrace(steps);
        calls->clear();QList<QTreeWidgetItem*> active;
        for(int n=0;n<steps.size();++n){
            auto s=steps[n].toObject();auto frames=s["frames"].toArray();
            int common=0;
            while(common<active.size() && common<frames.size()
                && active[common]->data(0,Qt::UserRole+1).toInt()==frames.at(common)["callStep"].toInt())++common;
            while(active.size()>common){
                auto item=active.takeLast();
                bool returned=n>0 && steps.at(n-1)["step"].toInt()+1==s["step"].toInt() && active.size()==common;
                if(returned && item->parent())item->setText(1,s["retVal"].toObject()["value"].toString());
                item->setData(1,Qt::UserRole,n);
            }
            while(active.size()<frames.size()){
                auto f=frames[active.size()].toObject();QStringList args;
                for(QJsonValue v:s["stack"].toArray())if(v["frameFp"]==f["frameIndex"] && v["role"]=="PARAM")args<<v["value"].toString();
                auto item=active.empty()?new QTreeWidgetItem(calls):new QTreeWidgetItem(active.last());
                item->setText(0,f["funcName"].toString()+"("+args.join(", ")+")");item->setData(0,Qt::UserRole,n);item->setData(0,Qt::UserRole+1,f["callStep"].toInt());active<<item;
            }
        }
        calls->expandToDepth(1);
        diagram->rebuild(calls);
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
    void search(bool replace){
        auto dialog=new QDialog(this);
        dialog->setAttribute(Qt::WA_DeleteOnClose);
        dialog->setWindowTitle(replace?"查找和替换":"查找");
        auto layout=new QFormLayout(dialog);
        auto needle=new QLineEdit(edit->textCursor().selectedText());
        auto value=new QLineEdit;
        layout->addRow("查找",needle);
        if(replace)layout->addRow("替换为",value);else value->setParent(dialog);
        value->setVisible(replace);
        auto note=new QLabel;
        auto next=new QPushButton("查找下一个");
        layout->addRow(next);
        next->setDefault(true);
        auto findNext=[=]{
            if(needle->text().isEmpty() || edit->isReadOnly())return;
            auto cursor=edit->document()->find(needle->text(),edit->textCursor(),QTextDocument::FindCaseSensitively);
            if(cursor.isNull())cursor=edit->document()->find(needle->text(),0,QTextDocument::FindCaseSensitively);
            if(!cursor.isNull())edit->setTextCursor(cursor);
            note->setText(cursor.isNull()?"未找到匹配项":"");
        };
        connect(next,&QPushButton::clicked,dialog,findNext);
        if(replace){
            auto one=new QPushButton("替换并查找");
            auto all=new QPushButton("全部替换");
            layout->addRow(one,all);
            connect(one,&QPushButton::clicked,dialog,[=]{
                auto c=edit->textCursor();
                if(!edit->isReadOnly() && c.hasSelection() && c.selectedText()==needle->text())c.insertText(value->text());
                findNext();
            });
            connect(all,&QPushButton::clicked,dialog,[=]{
                if(needle->text().isEmpty() || edit->isReadOnly())return;
                QTextCursor block(edit->document());block.beginEditBlock();
                auto c=block;
                int count=0;
                while(!(c=edit->document()->find(needle->text(),c,QTextDocument::FindCaseSensitively)).isNull()){
                    c.insertText(value->text());++count;
                }
                block.endEditBlock();
                note->setText(QString("已替换 %1 处").arg(count));
            });
        }
        layout->addRow(note);
        dialog->show();needle->selectAll();needle->setFocus();
    }

    bool discard(){
        return !modified||QMessageBox::question(this,"Lemon Studio","放弃未保存的修改？")==QMessageBox::Yes;
    }
    void closeEvent(QCloseEvent* e) override {if(!discard())e->ignore();}
    void load(QString path,bool execute=false){
        if(engine.state()!=QProcess::NotRunning || path.isEmpty()||!discard())return;
        QFile f(path);
        if(!f.open(QIODevice::ReadOnly)){message(f.errorString(),true);return;}
        file=QFileInfo(path).absoluteFilePath();edit->setPlainText(QString::fromUtf8(f.readAll()));modified=false;
        filename->setText("源代码 - "+QFileInfo(file).fileName());setWindowTitle("Lemon Studio - ["+QFileInfo(file).fileName()+"]");if(execute)run();
    }
    void save(bool as=false){
        auto path=(!as && QFileInfo(file).isAbsolute())?file:QFileDialog::getSaveFileName(this,"保存源码",file,"LemonC (*.lemon)");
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
        setAnchor(0);stop();logs=QStringList{"","",""};pages->setCurrentIndex(4);edit->locate(0);
        message("源码或设置已更新    ·    按 F5 重新编译");
    }
    bool writeInput(const QTemporaryDir& work){
        QFile f(work.filePath("stdin.txt"));auto bytes=runInput.toUtf8();
        if(f.open(QIODevice::WriteOnly)&&f.write(bytes)==bytes.size()&&f.flush())return true;
        message("无法保存本次程序输入",true);return false;
    }
    bool paused=false, cancelled=false;
    int debugStops=0;

    QString breakpoints() const {
        QStringList lines;
        for(int i=1;i<=edit->blockCount();++i)
            if(edit->hasBreakpoint(i))lines<<QString::number(i);
        return lines.join(',');
    }
    void resumeVm(QString mode){
        if(!paused)return;
        stop();paused=false;
        engine.write(mode.toUtf8()+" "+breakpoints().toUtf8()+"\n");
        status->setText("LemonVM 正在运行");
    }
    void pauseVm(){
        if(nativeActive || nativeOnly)return;
        stop();
        if(paused || engine.state()==QProcess::NotRunning)return;
        QFile request(temp.filePath("pause.request"));
        if(request.open(QIODevice::WriteOnly))status->setText("正在请求暂停…");
    }
    void stopVm(){
        stop();
        if(engine.state()!=QProcess::NotRunning){
            cancelled=true;paused=false;engine.kill();return;
        }
        firstFramePending=true;timeline->setValue(0);
    }
    void showInstructions(Arr instructions){
        QStringList lines;
        for(QJsonValue op:instructions)
            lines<<QString("%1    %2   %3").arg(op["pc"].toInt(),4,10,QChar('0')).arg(op["function"].toString(),-10).arg(op["text"].toString());
        asmView->setPlainText(lines.join('\n'));
    }
    void populateCompilation(){
        irPanel->loadProgram(result);
        graph->source=compiled.split(QChar(10));
        QSignalBlocker block(methods);
        QString prev=methods->currentText();methods->clear();
        for(QJsonValue fn:result["irFunctions"].toArray())methods->addItem(fn["name"].toString());
        methods->setCurrentIndex(qMax(0,methods->findText(prev)));
        jvm->setPlainText(result["jasminText"].toString().isEmpty()?"JVM 汇编生成失败":result["jasminText"].toString());
        lbc->setPlainText(result["lbcText"].toString());
        showInstructions(result["vmInstructions"].toArray());
    }
    void suspended(){
        if(cancelled)return;
        auto read=[this](QString name){
            QFile f(temp.filePath(name));
            return f.open(QIODevice::ReadOnly)?QJsonDocument::fromJson(f.readAll()).object():Obj{};
        };
        auto frame=read("paused.json");
        if(frame.isEmpty()){stopVm();return;}
        if(steps.isEmpty()){
            result=read("instructions.json");
            populateCompilation();
        }
        paused=true;stop();
        setAnchor(frame["startLine"].toInt(),frame["startColumn"].toInt());
        if(steps.size()>=128)steps.removeFirst();
        steps.append(frame);
        selectStage(5);pages->setCurrentIndex(3);
        timeline->setRange(0,int(steps.size())-1);timeline->setValue(timeline->maximum());
        buildCalls();step(timeline->value());
        logs[2]=frame["stdout"].toString();
        logs[0]=QString("实时暂停 · 第 %1 行 · 已执行 %2 条指令\n%3\nCtrl+F5 继续，F10 逐过程，F11 进入，Shift+F11 跳出")
                .arg(frame["startLine"].toInt()).arg(frame["step"].toInt()).arg(frame["nextInstruction"].toString());
        outputs->setCurrentIndex(0);showLog();
        status->setText(logs[0].section('\n',0,0));
        if(smoke && QCoreApplication::arguments().contains("--test-debug")){
            int line=frame["startLine"].toInt();
            if(diagram->count()<1 || frame["step"].toInt()<=2000 || engine.state()!=QProcess::Running || !logs[2].isEmpty()){
                QCoreApplication::exit(21);return;
            }
            ++debugStops;
            if(debugStops==1 && line==6){
                selectStage(4);
                if(jvm->extraSelections().empty() || lbc->extraSelections().empty()){
                    QCoreApplication::exit(42);return;
                }
                selectStage(5);advanceSource(SourceStep::Into);
            }
            else if(debugStops==2 && line==2)advanceSource(SourceStep::Out);
            else if(debugStops==3 && (line==6 || line==7))continueReplay();
            else QCoreApplication::exit(22);
        }
    }
    bool promptDisplayed=false;
    int liveRequests=0;
    void handleInputRequest(){
        while(engine.canReadLine()){
            auto parts=engine.readLine().trimmed().split(' ');
            if(parts[0]=="PAUSED"){suspended();continue;}
            if(parts.size()==2 && parts[0]=="OUTPUT"){
                logs[2]+=QString::fromUtf8(QByteArray::fromBase64(parts[1]));
                outputs->setCurrentIndex(2);
                showLog();
                continue;
            }
            if(parts.size()!=3 || !parts[0].startsWith("read"))continue;
            QString kind=QString::fromUtf8(parts[0]);
            int line=parts[1].toInt();
            edit->locate(line);
            QInputDialog dialog(this);
            dialog.setWindowTitle("LemonVM 等待输入");
            dialog.setLabelText(QString("第 %1 行 · 第 %2 次 %3()").arg(line).arg(parts[2].toInt()).arg(kind));
            if(!logs[2].isEmpty()){
                dialog.setLabelText(logs[2].right(240).toHtmlEscaped().replace("\n","<br>")+
                                    "<br><br>"+dialog.labelText());
            }
            dialog.setInputMode(QInputDialog::TextInput);
            auto field=dialog.findChild<QLineEdit*>();
            if(field && kind=="readInt")field->setValidator(new QIntValidator(INT_MIN,INT_MAX,field));
            if(smoke && QCoreApplication::arguments().contains("--test-finish")){
                promptDisplayed=logs[2]=="Enter count: " && outputs->currentIndex()==2 &&
                                dialog.labelText().contains("Enter count: ");
                QTimer::singleShot(0,&dialog,[&dialog]{dialog.setTextValue("7");dialog.accept();});
            }
            if(smoke && QCoreApplication::arguments().contains("--test-string")){
                QStringList answers{"Andy Lee","98.5","A"};
                auto answer=answers.value(liveRequests++);
                QTimer::singleShot(0,&dialog,[&dialog,answer]{dialog.setTextValue(answer);dialog.accept();});
            }
            if(smoke && QCoreApplication::arguments().contains("--test-live")){
                QStringList answers{"-7","8","+002"};
                auto value=answers.value(liveRequests++);
                QTimer::singleShot(0,&dialog,[&dialog,value]{dialog.setTextValue(value);dialog.accept();});
            }
            if(dialog.exec()!=QDialog::Accepted){engine.closeWriteChannel();continue;}
            if(kind!="readInt"){
                engine.write(dialog.textValue().toUtf8()+'\n');
                continue;
            }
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
    void finishNative(int code){
        nativeOutput+=engine.readAllStandardOutput();
        nativeActive=false;
        edit->setReadOnly(false);compile->setEnabled(true);opt->setEnabled(true);
        if(nativeButton)nativeButton->setEnabled(true);
        if(cancelled){cancelled=false;invalidate();message("已停止原生运行");return;}
        logs[2]=QString::fromUtf8(nativeOutput);
        if(code!=0){
            QFile err(temp.filePath("errors.txt"));
            QString error;
            if(err.open(QIODevice::ReadOnly))error=QString::fromUtf8(err.readAll()).trimmed();
            if(error.isEmpty())error=engine.errorString();
            message("原生运行失败\n"+error,true);
            auto match=QRegularExpression("ERROR (\\d+):(\\d+)").match(error);
            if(match.hasMatch())edit->locate(match.captured(1).toInt());
        }else{
            message("原生运行完成    ·    C++ LemonVM");
            outputs->setCurrentIndex(2);showLog();
        }
        if(smoke && QCoreApplication::arguments().contains("--test-native")){
            if(nativePass==0 && code==0 && logs[2].trimmed()=="count=20, fib=3"){
                nativePass++;
                edit->setPlainText("class Test {void main(){printf(\"%d\",readInt()+1);}}");
                inputBox->setPlainText("41");
            }else if(nativePass==1 && code==0 && logs[2]=="42"){
                nativePass++;
                edit->setPlainText("class Test {void main(){int x=false;}}");
            }else{
                bool ok=nativePass==2 && code!=0 && logs[1].contains("SEMANTIC ERROR");
                if(!ok || nativeOnly){QCoreApplication::exit(ok?0:25);return;}
                edit->setPlainText(R"(class Test {void main(){printf("java");}})");
                QTimer::singleShot(0,this,[this]{compile->click();});
                return;
            }
            QTimer::singleShot(0,this,[this]{run(false,true);});
        }
    }

    void run(bool entry=false,bool native=false){
        if(engine.state()!=QProcess::NotRunning)return;
        native = native || nativeOnly;
        debounce.stop();++revision;
        invalidate();result=Obj{};compiled=edit->toPlainText();runInput=inputBox->toPlainText();compiledOpt=opt->isChecked();
        if(!temp.isValid())temp=QTemporaryDir(dir()+"/session-XXXXXX");if(!temp.isValid()){message("无法创建工作目录",true);return;}
        if(!writeInput(temp))return;
        QString path=temp.filePath("source.lemon");
        if(native){
            for(QString part:{"lemon.exe","front.lbc","back.lbc"}){
                if(!QFileInfo::exists(dir()+"/native/"+part)){message("缺少原生组件 "+part,true);return;}
            }
            if(!QDir(temp.path()).mkpath("native")){message("无法创建原生运行目录",true);return;}
            QString name=QFileInfo(file).fileName();
            if(!name.endsWith(".lemon"))name="Untitled.lemon";
            path=temp.filePath("native/"+name);
        }
        QFile f(path);
        auto bytes=compiled.toUtf8();
        if(!f.open(QIODevice::WriteOnly)||f.write(bytes)!=bytes.size()){message(f.errorString(),true);return;}
        f.close();QFile::remove(temp.filePath("trace.json"));
        paused=false;cancelled=false;steps=Arr{};
        QFile::remove(temp.filePath("pause.request"));
        edit->setReadOnly(true);opt->setEnabled(false);
        compile->setEnabled(false);message("正在分析源码并记录 LemonVM 执行过程…");
        engine.setWorkingDirectory(temp.path());
        engine.setStandardErrorFile(temp.filePath("errors.txt"));
        if(nativeButton)nativeButton->setEnabled(false);
        if(native){
            nativeActive=true;nativeOutput.clear();edit->underlineErrors(Arr{});
            message("原生编译运行中…    ·    使用程序输入面板");
            engine.setStandardInputFile(temp.filePath("stdin.txt"));
            engine.start(dir()+"/native/lemon.exe",{"run",path});
            return;
        }
        engine.setStandardInputFile(QString());
        engine.start(dir()+"/runtime/bin/java.exe",{"-Xmx512m","-Djava.io.tmpdir="+temp.path(),"-cp",dir()+"/engine.jar;"+dir()+"/jasmin.jar","Bridge",compiledOpt?"true":"false","interactive",entry?"into":"continue",breakpoints()});
    }
    void complete(int code){
        if(nativeActive){finishNative(code);return;}
        if(nativeButton)nativeButton->setEnabled(true);
        paused=false;edit->setReadOnly(false);opt->setEnabled(true);
        compile->setEnabled(true);
        if(cancelled){cancelled=false;invalidate();message("已停止运行");return;}
        QFile f(temp.filePath("trace.json"));
        if(compiled!=edit->toPlainText()||compiledOpt!=opt->isChecked()){invalidate();return;}
        if(code||!f.open(QIODevice::ReadOnly)){
            QFile err(temp.filePath("errors.txt"));if(err.open(QIODevice::ReadOnly))message("编译进程失败   "+QString::fromLocal8Bit(err.readAll()).left(200),true);else message("编译进程失败",true);return;
        }
        result=QJsonDocument::fromJson(f.readAll()).object();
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
        populateCompilation();
        timeline->setRange(0,qMax(0,int(steps.size()-1)));timeline->setValue(0);
        firstFramePending=true;
        buildCalls();refresh();
        if(!ds.empty()){
            if(ds.first().toObject()["stage"]=="RUNTIME"){
                selectStage(5);timeline->setValue(timeline->maximum());step(timeline->value());
                status->setText("运行异常 · 已定位错误现场");
            }
            edit->mark(diagnosticRange(ds.first().toObject()));
        }
        if(smoke)QTimer::singleShot(300,this,[this]{test();});
    }
    int inputTestPass=0;
    void test(){
        if(QCoreApplication::arguments().contains("--test-native")){
            QCoreApplication::exit(logs[2]=="java"?0:26);return;
        }
        if(QCoreApplication::arguments().contains("--test-generate-ir")){
            if(inputTestPass++==0){load(dir()+"/examples/GenerateIR.lemon",true);return;}
            bool ok=logs[2].startsWith("CLASS GenerateIR") && logs[2].contains("FUNC main VOID")
                && logs[2].contains("BR_TRUE ") && logs[2].trimmed().endsWith("DONE");
            QCoreApplication::exit(ok ? 0 : 24);return;
        }
        if(QCoreApplication::arguments().contains("--test-semantic")){
            if(inputTestPass++==0){load(dir()+"/examples/Semantic.lemon",true);return;}
            const QRegularExpression result("^SEMANTIC OK nodes=[1-9][0-9]* methods=[1-9][0-9]* bindings=[1-9][0-9]*$");
            QCoreApplication::exit(result.match(logs[2].trimmed()).hasMatch() ? 0 : 23);return;
        }
        if(QCoreApplication::arguments().contains("--test-parser")){
            if(inputTestPass++==0){load(dir()+"/examples/Parser.lemon",true);return;}
            bool ok=logs[2].startsWith("AST root=1 nodes=") && logs[2].contains(" Method ")
                && logs[2].contains(" Binary ") && logs[2].trimmed().endsWith(" root");
            QCoreApplication::exit(ok ? 0 : 22);return;
        }
        if(QCoreApplication::arguments().contains("--test-lexer")){
            if(inputTestPass++==0){load(dir()+"/examples/Lexer.lemon",true);return;}
            bool ok=logs[2].startsWith("1:1-1:6 Class class") && logs[2].trimmed().endsWith(" EOF EOF");
            QCoreApplication::exit(ok ? 0 : 21);return;
        }
        if(QCoreApplication::arguments().contains("--test-ir")){
            if(inputTestPass++==0){load(dir()+"/examples/Flow.lemon",true);return;}
            selectStage(6);sourcePicked(10,24);
            bool ok=stage()==6 && pages->currentWidget()==irPanel && logs[2]=="43 113";
            ok &= irPanel->verifyMerge() && anchor==10;
            QApplication::processEvents();grab().save(dir()+"/ir-flow.png");
            sourcePicked(3,21);ok &= irPanel->verifyFold();
            QApplication::processEvents();grab().save(dir()+"/ir-fold.png");
            selectStage(4);ok &= !jvm->extraSelections().empty() && !lbc->extraSelections().empty();
            QCoreApplication::exit(ok?0:51);return;
        }
        if(QCoreApplication::arguments().contains("--test-link")){
            if(inputTestPass++==0){load(dir()+"/examples/Students.lemon",true);return;}
            bool ok=logs[2]=="Lemon 18 172.5";
            selectStage(2);sourcePicked(25,10);
            ok &= list->currentRow()>=0 && list->item(list->currentRow(),2)->text()=="students";
            selectStage(0);ok &= anchor==25 && methods->currentText()=="main";
            selectStage(1);ok &= anchor==25;
            selectStage(4);ok &= !jvm->extraSelections().empty() && !lbc->extraSelections().empty();
            selectStage(5);ok &= steps.at(timeline->value())["startLine"].toInt()==25;
            sourcePicked(16,15);int first=timeline->value();seekLine(true);
            ok &= timeline->value()>first && steps.at(timeline->value())["startLine"].toInt()==16;
            selectStage(3);sourcePicked(15,10);
            ok &= list->currentRow()>=0 && anchor==15;
            selectStage(1);ok &= methods->currentText()=="total";
            QApplication::processEvents();grab().save(dir()+"/linked-flow.png");
            selectStage(4);sourcePicked(25,10);
            QApplication::processEvents();grab().save(dir()+"/linked-code.png");
            QCoreApplication::exit(ok?0:41);return;
        }
        if(QCoreApplication::arguments().contains("--test-visual")){
            selectStage(5);instructionTabs->setCurrentIndex(1);state->setCurrentIndex(1);
            auto shot=[this](QString name){
                QApplication::processEvents();
                return grab().save(dir()+"/visual-"+name+".png");
            };
            if(inputTestPass==0){
                if(!diagram->hasResult("fib(4)","3") || diagram->count()<10){QCoreApplication::exit(31);return;}
                if(!diagram->testJump("fib(4)")){QCoreApplication::exit(36);return;}
                int n=0;
                for(int i=0;i<steps.size();++i)if(steps.at(i)["frames"].toArray().size()>=4)n=i;
                timeline->setValue(n);diagram->fit();
                if(!n || !shot("recursion")){QCoreApplication::exit(32);return;}
                ++inputTestPass;load(dir()+"/examples/Matrix.lemon",true);return;
            }
            if(inputTestPass==1){
                instructionTabs->setCurrentIndex(0);
                for(int n=0;n<steps.size();++n){
                    auto a=steps.at(n)["heap"].toArray().at(0);
                    if(a["access"].toInt(-1)!=3 || a["accessValue"]!="11")continue;
                    timeline->setValue(n);
                    if(!arrayPanel->verify(3,"11",3) || !shot("matrix")){QCoreApplication::exit(33);return;}
                    ++inputTestPass;
                    edit->setPlainText("class Tail {void main(){int a[90];a[81]=17;a[84]=0-9;a[81]=22;}}");
                    run();return;
                }
                QCoreApplication::exit(34);return;
            }
            if(inputTestPass==3){
                instructionTabs->setCurrentIndex(0);
                timeline->setValue(timeline->maximum());arrayPanel->bars(true);
                bool sorted=logs[2].trimmed()=="1 3 4 8 9" && arrayPanel->verify(0,"1",-1) && arrayPanel->verify(4,"9",-1);
                QCoreApplication::exit(sorted && shot("sort")?0:37);return;
            }
            bool first=false,last=false;
            for(int n=0;n<steps.size();++n){
                auto a=steps.at(n)["heap"].toArray().at(0);
                if(a["access"].toInt(-1)!=81)continue;
                timeline->setValue(n);
                first|=arrayPanel->verify(81,"17",-1);
                last|=arrayPanel->verify(81,"22",-1);
            }
            arrayPanel->bars(true);
            if(!first || !last || !shot("bars")){QCoreApplication::exit(35);return;}
            ++inputTestPass;
            edit->document()->setModified(false);modified=false;
            inputBox->setPlainText("5 8 3 9 1 4");
            load(dir()+"/examples/InputSort.lemon",true);return;
        }
        if(QCoreApplication::arguments().contains("--test-debug")){
            if(inputTestPass++==0){
                edit->setPlainText("class Late {\n int inc(int n){return n+1;}\n void main(){\n int i;\n for(i=0;i<1200;i++){}\n i=inc(i);\n printf(\"%d\",i);\n }\n}");
                edit->toggleBreakpoint(edit->document()->findBlockByNumber(5));
                run();return;
            }
            QCoreApplication::exit(debugStops==3 && logs[2]=="1201"?0:23);return;
        }
        if(QCoreApplication::arguments().contains("--test-editor")){
            edit->clear();
            QKeyEvent brace(QEvent::KeyPress,Qt::Key_BraceLeft,Qt::ShiftModifier,"{");
            QApplication::sendEvent(edit,&brace);
            QKeyEvent enter(QEvent::KeyPress,Qt::Key_Return,Qt::NoModifier,"\r");
            QApplication::sendEvent(edit,&enter);
            if(edit->toPlainText()!="{\n    \n}"){QCoreApplication::exit(13);return;}
            file=temp.filePath("Saved.lemon");
            edit->setPlainText("class Invalid {void main(){String s=1;}}");
            save();
            QFile saved(file);
            if(modified || !saved.open(QIODevice::ReadOnly) || saved.readAll()!=edit->toPlainText().toUtf8())QCoreApplication::exit(14);
            return;
        }
        if(QCoreApplication::arguments().contains("--test-string")){
            if(inputTestPass++==0){load(dir()+"/examples/Greeting.lemon",true);return;}
            QCoreApplication::exit(logs[2]=="Hello Andy Lee 8 A 98.5 A" && liveRequests==3?0:16);return;
        }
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
            if(inputTestPass++==0){inputBox->setPlainText("3");load(dir()+"/examples/InputSort.lemon",true);return;}
            QCoreApplication::exit(liveRequests==3 && logs[2].trimmed()=="-7 2 8"?0:8);
            return;
        }
        if(QCoreApplication::arguments().contains("--test-input")){
            if(inputTestPass==0){
                ++inputTestPass;outputs->setCurrentIndex(3);
                inputBox->setPlainText("5 8 3 9 1 4");load(dir()+"/examples/InputSort.lemon",true);return;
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
        if((!paused && !compile->isEnabled())||result.empty()||compiled!=edit->toPlainText()||compiledOpt!=opt->isChecked())return;
        stop();history.clear();int tab=stage();
        if(tab==6){
            pages->setCurrentWidget(irPanel);
            irPanel->locate(methods->currentIndex(),anchor,anchorColumn);
            return;
        }
        if(tab<2){
            pages->setCurrentIndex(0);
            auto a=tab==0?result["typedAst"].toObject()["children"].toArray():result["irFunctions"].toArray();
            if(methods->currentIndex()<0||methods->currentIndex()>=a.size())return;
            history<<a.at(methods->currentIndex()).toObject();display();
            if(tab==1&&anchor)graph->focusLine(anchor);
            if(tab==0&&anchor)inspect(anchor,anchorColumn);
        }else if(tab<4){
            pages->setCurrentIndex(1);patchFunction.clear();patchGraph->setVisible(tab==3);QSignalBlocker tableBlock(list);list->clear();
            bool tok=tab==2;Arr entries=result[tok?"tokens":"backpatchTrace"].toArray();
            list->setHorizontalHeaderLabels({tok?"行 / 列":"步骤","类别",tok?"源码":"回填操作"});
            list->setRowCount(entries.size());
            QHash<QString,int> patchLines;QHash<QString,QString> patchBlocks;int i=0;
            for(QJsonValue entry:entries){
                auto v=entry.toObject();int line=v["startLine"].toInt();
                if(!tok && !line)line=QRegularExpression("@(\\d+):").match(v["text"].toString()).captured(1).toInt();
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
                item->setData(Qt::UserRole,line);item->setData(Qt::UserRole+3,v);list->setItem(i,0,item);
                list->setItem(i,1,new QTableWidgetItem(v["kind"].toString()));
                auto text=new QTableWidgetItem(v[tok?"lexeme":"text"].toString());text->setToolTip(text->text());list->setItem(i++,2,text);
            }
            list->resizeColumnToContents(2);
            int chosen=-1;
            for(int r=0;anchor && r<list->rowCount();++r){
                auto span=list->item(r,0)->data(Qt::UserRole+3).toJsonObject();
                if(list->item(r,0)->data(Qt::UserRole).toInt()!=anchor)continue;
                if(chosen<0)chosen=r;
                if(matches(span)){chosen=r;break;}
            }
            if(chosen>=0){
                list->selectRow(chosen);list->scrollToItem(list->item(chosen,0));
                if(!tok)showPatch(chosen);
            }else if(tab==3 && list->rowCount()){
                if(!anchor){list->selectRow(0);showPatch(0);}
                else{patchGraph->hide();status->setText(QString("L%1 没有对应的回填事件").arg(anchor));}
            }
        }else if(tab==4){pages->setCurrentIndex(2);linkCode();}
        else{
            pages->setCurrentIndex(3);
            if(paused && !steps.isEmpty()){
                auto frame=steps.at(timeline->value());
                setAnchor(frame["startLine"].toInt(),frame["startColumn"].toInt());
                step(timeline->value());
            }else if(anchor)seekLine();else step(timeline->value());
        }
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
        if(line){patchGraph->show();if(line!=anchor)setAnchor(line);patchGraph->focusLine(line);edit->locate(line);}
        patchGraph->focusRoute(item->data(Qt::UserRole+2).toString());
    }
    void display(){
        bool cfg=stage()==1;
        up->setVisible(!cfg);up->setEnabled(history.size()>1);
        auto o=history.last();
        if(cfg){
            Obj counts;
            for(QJsonValue event:result["vmTrace"].toObject()["flowCounts"].toArray()){
                if(event["function"]!=o["name"])continue;
                QString key=event["from"].toString();
                if(event["to"].isString())key+=" → "+event["to"].toString();
                counts[key]=counts[key].toInt()+event["count"].toInt();
            }
            if(result.contains("vmTrace"))o["counts"]=counts;
        }
        graph->showGraph(o,cfg);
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
        if(paused){resumeVm("continue");return;}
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
        if(paused){resumeVm(mode==SourceStep::Into?"into":mode==SourceStep::Over?"over":"out");return;}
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
        arrayPanel->showFrame(n,s,previous);
        diagram->showFrame(n);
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
        setObjectName("studio");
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
        tool("doc","新建",[this]{if(engine.state()==QProcess::NotRunning && discard()){file="Untitled.lemon";filename->setText("源代码 - "+file);setWindowTitle("Lemon Studio - ["+file+"]");edit->clear();modified=false;edit->setFocus();}},fm,QKeySequence::New);
        tool("open","打开",[this]{load(QFileDialog::getOpenFileName(this,"打开源码",dir()+"/examples","LemonC (*.lemon)"));},fm,QKeySequence::Open);
        tool("save","保存",[this]{save();},fm,QKeySequence::Save);
        fm->addAction("另存为",this,[this]{save(true);},QKeySequence("Ctrl+Shift+S"));
        em->addAction("查找",this,[this]{search(false);},QKeySequence::Find);
        em->addAction("替换",this,[this]{search(true);},QKeySequence("Ctrl+H"));
        fm->addAction("退出",this,&QWidget::close);
        auto sep=[&]{auto l=new QFrame;l->setFrameShape(QFrame::VLine);l->setFrameShadow(QFrame::Sunken);h->addWidget(l);};
        sep();tool("✂","剪切",[this]{edit->cut();},em);tool("▣","复制",[this]{edit->copy();},em);
        tool("▤","粘贴",[this]{edit->paste();},em);sep();
        tool("↶","撤销",[this]{edit->undo();},em);tool("↷","重做",[this]{edit->redo();},em);sep();
        compile=tool("run",nativeOnly?"原生运行":"编译运行",[this]{run();},bm,QKeySequence(Qt::Key_F5));
        if(!nativeOnly && QFileInfo::exists(dir()+"/native/lemon.exe")){
            nativeButton=tool("run","原生运行",[this]{run(false,true);},bm,QKeySequence(Qt::Key_F7));
            nativeButton->setToolTip("F7 使用原生 LemonVM 和程序输入面板，不记录调试过程");
        }
        sep();
        if(!nativeOnly){
        dm->addAction("启动实时调试",this,[this]{run(true);},QKeySequence(Qt::Key_F6));
        tool("Ⅱ","暂停",[this]{pauseVm();},dm);
        }
        tool("■",nativeOnly?"停止运行":"停止运行或回放",[this]{stopVm();},dm,QKeySequence(Qt::SHIFT|Qt::Key_F5));
        if(!nativeOnly){
        dm->addAction("设置或取消当前行断点",this,[this]{edit->toggleBreakpoint(edit->textCursor().block());},QKeySequence(Qt::Key_F9));
        dm->addAction("继续到下一断点",this,[this]{continueReplay();},QKeySequence(Qt::CTRL|Qt::Key_F5));
        tool("➜","逐过程（跳过调用）",[this]{advanceSource(SourceStep::Over);},dm,QKeySequence(Qt::Key_F10));
        tool("↘","逐语句（进入调用）",[this]{advanceSource(SourceStep::Into);},dm,QKeySequence(Qt::Key_F11));
        tool("↗","跳出当前函数",[this]{advanceSource(SourceStep::Out);},dm,QKeySequence(Qt::SHIFT|Qt::Key_F11));
        h->addStretch();button(h,"折叠对照",[this]{compareFold();});h->addWidget(opt);opt->setChecked(true);
        }else{
            opt->setParent(this);opt->hide();
            h->addStretch();label(h,"原生模式  ·  F5 运行    Shift+F5 停止");
            vmMenu->menuAction()->setVisible(false);dm->setTitle("运行(&R)");
        }
        auto nav=band(v,"tools");nav->setContentsMargins(5,0,0,0);
        tabs->setExpanding(false);tabs->setDrawBase(false);nav->addWidget(tabs);nav->addStretch();
        nav->addWidget(location);
        button(nav,"下一次命中",[this]{
            if(!anchor || paused || !compile->isEnabled())return;
            if(stage()!=5)selectStage(5);else seekLine(true);
        });
        QStringList names{"语法树","控制流","词法分析","回填","双后端","执行回放","中间代码 IR"};
        for(int i:{2,0,6,1,3,4,5}){
            tabs->setTabData(tabs->addTab(names[i]),i);
            vmMenu->addAction(names[i],this,[this,i]{selectStage(i);});
        }
        selectStage(0);
        auto vertical=new QSplitter(Qt::Vertical);vertical->setChildrenCollapsible(false);vertical->setHandleWidth(5);
        v->addWidget(vertical,1);vertical->setContentsMargins(5,5,5,3);
        auto split=new QSplitter;split->setHandleWidth(5);split->setChildrenCollapsible(false);vertical->addWidget(split);
        auto left=new QWidget;auto right=new QWidget;split->addWidget(left);split->addWidget(right);
        if(nativeOnly){right->hide();nav->parentWidget()->hide();}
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
        edit->inspect=[this](int l,int c){sourcePicked(l,c);};
        detail->setWordWrap(true);detail->setMaximumHeight(80);
        auto tablePage=new QWidget;pages->addWidget(tablePage);auto tv=column(tablePage);auto th=row(tv);
        auto advance=[this](int delta){
            int r=qBound(0,list->currentRow()+delta,qMax(0,list->rowCount()-1));
            if(auto item=list->item(r,0)){list->selectRow(r);setAnchor(item->data(Qt::UserRole).toInt(),item->data(Qt::UserRole+3).toJsonObject()["startColumn"].toInt());if(anchor)edit->locate(anchor);}
        };
        button(th,"上一步",[advance]{advance(-1);});button(th,"下一步",[advance]{advance(1);});
        button(th,"查看控制流",[this]{if(auto item=list->item(list->currentRow(),2)){int m=methods->findText(item->text().section(':',0,0));if(m>=0){QSignalBlocker block(methods);methods->setCurrentIndex(m);}}selectStage(1);});th->addStretch();auto patchSplit=new QSplitter(Qt::Vertical);tv->addWidget(patchSplit);patchSplit->addWidget(list);
        patchGraph=new Graph(false);patchGraph->pick=[this](Obj o,bool){setAnchor(o["startLine"].toInt());edit->locate(anchor);};
        patchSplit->addWidget(patchGraph);patchSplit->setSizes({220,360});
        connect(list,&QTableWidget::currentCellChanged,this,[this](int r,int,int,int){showPatch(r);});
        list->setColumnCount(3);list->setColumnWidth(1,155);
        list->verticalHeader()->hide();list->setShowGrid(false);list->setAlternatingRowColors(true);
        list->horizontalHeader()->setStretchLastSection(true);list->setSelectionBehavior(QAbstractItemView::SelectRows);
        list->setEditTriggers(QAbstractItemView::NoEditTriggers);
        connect(list,&QTableWidget::cellClicked,this,[this](int r,int){auto cell=list->item(r,0);auto span=cell->data(Qt::UserRole+3).toJsonObject();
            setAnchor(cell->data(Qt::UserRole).toInt(),span["startColumn"].toInt());
            if(stage()==2)edit->mark(span);else edit->locate(anchor);});
        auto dual=new QSplitter;pages->addWidget(dual);
        for(int i=0;i<2;i++){
            auto pane=new QWidget;dual->addWidget(pane);auto pv=column(pane);
            label(row(pv),i?"LemonVM    /    .lbc":"JVM    /    Jasmin");
            auto view=viewer(pane);pv->addWidget(view);if(i)lbc=view;else jvm=view;
            connect(view,&QPlainTextEdit::cursorPositionChanged,this,[this,view,i]{reverseCode(view,i?"lbcLines":"jvmLines");});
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
        button(controls,"下一条指令",[this]{if(paused){resumeVm("instruction");return;}stop();timeline->setValue(timeline->value()+1);});
        controls->addWidget(timeline,1);counter=label(controls,"");counter->setMinimumWidth(92);
        auto vmSplit=new QSplitter;vv->addWidget(vmSplit,1);
        calls->setHeaderLabels({"调用 · 点击跳至进入","返回值"});vmSplit->addWidget(instructionTabs);
        calls->setIndentation(14);
        calls->header()->setStretchLastSection(false);
        calls->header()->setSectionResizeMode(QHeaderView::ResizeToContents);
        auto visual=new QWidget;
        auto treeLayout=new QVBoxLayout(visual);
        auto buttons=new QHBoxLayout;treeLayout->addLayout(buttons);
        button(buttons,"−",[this]{diagram->zoom(1/1.18);});
        button(buttons,"＋",[this]{diagram->zoom(1.18);});
        button(buttons,"适应窗口",[this]{diagram->fit();});
        button(buttons,"当前调用",[this]{diagram->focusCurrent();});buttons->addStretch();
        treeLayout->addWidget(diagram,1);
        auto hint=new QLabel("单击进入现场   ·   Shift + 单击返回现场");
        hint->setWordWrap(true);treeLayout->addWidget(hint);
        diagram->seek=[this](int n){stop();timeline->setValue(n);};
        instructionTabs->addTab(visual,"递归图");
        instructionTabs->addTab(calls,"调用树");
        connect(calls,&QTreeWidget::itemClicked,this,[this](QTreeWidgetItem* item,int col){
            auto where=item->data(col,Qt::UserRole);if(where.isValid()){stop();timeline->setValue(where.toInt());}
        });
        asmView=viewer(nullptr);instructionTabs->insertTab(0,asmView,"执行指令");instructionTabs->setCurrentIndex(0);
        connect(instructionTabs,&QTabWidget::currentChanged,this,[this](int index){
            if(index==1)diagram->focusCurrent();
        });
        auto statePanel=new QWidget;vmSplit->addWidget(statePanel);
        auto inspector=column(statePanel);inspector->addWidget(registers);
        registers->setMargin(6);
        inspector->addWidget(state);
        auto locals=new QWidget;auto layout=column(locals);layout->addWidget(showTemps);layout->addWidget(slotsView);
        setupTable(slotsView,{"槽位","名称","当前值"});setupTable(heapView,{"数组","下标","当前值"});
        setupTable(framesView,{"函数","帧指针"});
        state->addTab(locals,"栈槽");state->addTab(arrayPanel,"数组图");state->addTab(heapView,"堆数组");state->addTab(framesView,"调用栈");
        memory=viewer(nullptr);memory->setObjectName("memory");state->addTab(memory,"事件与输出");
        connect(showTemps,&QCheckBox::toggled,this,[this]{step(timeline->value());});
        vmSplit->setSizes({500,420});
        for(auto w:{vm,dual->widget(0),dual->widget(1)})w->setStyleSheet("QWidget {background:#e2ebf7;} QPlainTextEdit {background:white;}");auto empty=new QLabel("按 F5 编译并查看结果");empty->setStyleSheet("background:white;");empty->setAlignment(Qt::AlignCenter);pages->addWidget(empty);
        pages->addWidget(irPanel);
        irPanel->selected=[this](Obj op){
            setAnchor(op["startLine"].toInt(),op["startColumn"].toInt());edit->mark(op);
        };
        auto bottom=new QWidget;vertical->addWidget(bottom);auto bv=column(bottom);
        outputs->setObjectName("outputs");outputs->setExpanding(false);outputs->setDrawBase(false);
        outputs->addTab(glyph("doc"),"编译输出");outputs->addTab(style()->standardIcon(QStyle::SP_MessageBoxCritical),"错误列表");outputs->addTab(style()->standardIcon(QStyle::SP_ComputerIcon),"程序输出");
        outputs->addTab("程序输入");
        inputBox->setPlaceholderText("整数、小数、字符用空白分隔，readLine() 按行读取。按 F5 运行");
        bv->addWidget(outputs);bv->addWidget(inputBox,1);inputBox->hide();bv->addWidget(logView,1);logView->setObjectName("output");logView->setReadOnly(true);
        connect(logView,&QPlainTextEdit::cursorPositionChanged,this,[this]{
            if(!outputs||outputs->currentIndex()!=1||compiled!=edit->toPlainText())return;
            auto ds=result["diagnostics"].toArray();int i=logView->textCursor().blockNumber();
            if(i>=0&&i<ds.size())edit->mark(diagnosticRange(ds.at(i).toObject()));
        });
        connect(outputs,&QTabBar::currentChanged,this,[this]{showLog();});
        auto foot=band(v,"foot");status=label(foot,"就绪","state");foot->addStretch();auto pos=label(foot,"Ln 1, Col 1");label(foot,"    |    INS    |    UTF-8    ");
        connect(edit,&QPlainTextEdit::cursorPositionChanged,this,[=]{auto c=edit->textCursor();pos->setText(QString("Ln %1, Col %2").arg(c.blockNumber()+1).arg(c.positionInBlock()+1));});
        if(!nativeOnly)wm->addAction("显示 / 隐藏源代码",this,[left]{left->setVisible(left->isHidden());});
        wm->addAction("显示 / 隐藏输出",this,[bottom]{bottom->setVisible(bottom->isHidden());});
        wm->addAction("还原布局",this,[=]{left->show();bottom->show();split->setSizes({515,965});vertical->setSizes({620,142});});
        if(nativeOnly)help->addAction("关于 Lemon Studio",this,[this]{QMessageBox::about(this,"Lemon Studio","原生版 · F5 运行，请在程序输入面板预先填写输入。");});
        else help->addAction("关于 Lemon Studio",this,[this]{QMessageBox::about(this,"Lemon Studio","LemonC 编译过程可视化\nF5 编译运行    F10 单步执行\n双击节点展开子树，滚轮缩放，拖动平移。");});
        split->setSizes({515,965});vertical->setSizes({620,142});
        connect(&clock,&QTimer::timeout,this,[this]{timeline->setValue(timeline->value()+1);if(!steps.isEmpty() && hitsBreakpoint(timeline->value()))stop();});
        connect(timeline,&QSlider::valueChanged,this,[this](int n){firstFramePending=(n==0);step(n);
            if(!linking && n<steps.size() && stage()==5){
                auto frame=steps.at(n).toObject();
                if(frame["startLine"].toInt()>0)setAnchor(frame["startLine"].toInt(),frame["startColumn"].toInt());
            }});
        connect(timeline,&QSlider::sliderPressed,this,[this]{stop();});
        connect(methods,&QComboBox::currentIndexChanged,this,[this]{refresh();});
        connect(tabs,&QTabBar::currentChanged,this,[this]{refresh();});
        debounce.setSingleShot(true);debounce.setInterval(450);
        connect(&debounce,&QTimer::timeout,this,[this]{checkSource();});
        connect(&checker,&QProcess::finished,this,[this](int code){checked(code);});
        connect(&checker,&QProcess::errorOccurred,this,[this](QProcess::ProcessError err){
            if(err==QProcess::FailedToStart && checking==revision)status->setText("无法启动实时检查");
        });
        connect(edit,&QPlainTextEdit::textChanged,this,[this]{
            modified=true;invalidate();++revision;if(!nativeOnly)debounce.start();
        });
        connect(opt,&QCheckBox::toggled,this,[this]{invalidate();});
        connect(&engine,&QProcess::readyReadStandardOutput,this,[this]{if(nativeActive)nativeOutput+=engine.readAllStandardOutput();else handleInputRequest();});
        connect(&engine,&QProcess::finished,this,[this](int code){complete(code);});
        connect(&engine,&QProcess::errorOccurred,this,[this](auto error){
            if(error!=QProcess::FailedToStart)return;
            nativeActive=false;paused=false;edit->setReadOnly(false);opt->setEnabled(true);
            compile->setEnabled(true);if(nativeButton)nativeButton->setEnabled(true);
            message(engine.errorString(),true);
        });
        QTimer::singleShot(0,this,[this]{load(dir()+"/Orbit.lemon",false);
            if(smoke && nativeButton && QCoreApplication::arguments().contains("--test-native"))nativeButton->click();
            else compile->click();});
    }
    ~Studio(){checker.disconnect(this);if(checker.state()!=QProcess::NotRunning){checker.kill();checker.waitForFinished();}engine.disconnect(this);if(engine.state()!=QProcess::NotRunning){engine.kill();engine.waitForFinished();}}
};
int main(int argc,char**argv){
    QSurfaceFormat format;format.setSamples(4);QSurfaceFormat::setDefaultFormat(format);QApplication app(argc,argv);app.setStyle("Fusion");app.setStyleSheet(theme);
    app.setApplicationVersion(LEMON_VERSION);
    app.setWindowIcon(QIcon(":/lemonc.png"));
    bool smoke=app.arguments().contains("--test");
    if(smoke && app.windowIcon().pixmap(32,32).isNull()) return 91;
    QOpenGLContext probe;
    bool gl=QFileInfo::exists(dir()+"/runtime/bin/java.exe") && !app.arguments().contains("--raster")&&probe.create()&&probe.format().majorVersion()>=2;
    Studio window(gl,smoke);window.show();
    if(smoke)QTimer::singleShot(25000,[]{QCoreApplication::exit(5);});
    return app.exec();
}
