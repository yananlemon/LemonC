#pragma once
#include <QtWidgets>
#include <cmath>

// Replay uses indexed writes for the tail. A suspended VM sends a standalone image.
class ArrayPanel : public QWidget {
    struct Description {
        QString name;
        int rows=-1,cols=-1;
    };
    struct Cell {
        QRect rect;
        int index;
        QString value,oldValue;
    };
    QComboBox *arrays=new QComboBox,*mode=new QComboBox;
    QSpinBox *page=new QSpinBox;
    QCheckBox *follow=new QCheckBox("跟随读写");
    QLabel *info=new QLabel,*details=new QLabel;
    QWidget *canvas=new QWidget;
    QHash<int,Description> shapes;
    QHash<int,QHash<int,QMap<int,QString>>> writes;
    QHash<int,QJsonObject> heap,previous;
    QList<Cell> cells;
    QMap<QString,int> cursors;
    int frame=0,ref=-1,selected=-1;
    static constexpr int widthCells=6,heightCells=4;
    static QString varName(QJsonValue v){return v["label"].toString().section(' ',1,1);}
    static QString key(QJsonValue v){return QString::number(v["frameFp"].toInt())+":"+varName(v);}
    QString valueAt(const QJsonObject& a,int i,int n) const {
        if(a.isEmpty() || n<0)return {};
        if(a["access"].toInt(-1)==i)return a["accessValue"].toString();
        if(i<64)return a["elements"].toArray().at(i)["value"].toString();
        if(a.contains("tail"))return a["tail"].toArray().at(i-64).toString("…");
        auto history=writes.value(ref).value(i);
        auto it=history.upperBound(n);
        if(it!=history.cbegin())return (--it).value();
        QString type=a["elementType"].toString();
        if(type=="BOOL")return "false";
        if(type=="FLOAT")return "0.0f";
        if(type=="DOUBLE")return "0.0d";
        return "0";
    }
    static double number(QString s){
        if(s=="true")return 1;
        if(s.endsWith('d')||s.endsWith('f'))s.chop(1);
        auto v=s.toDouble();return std::isfinite(v)?v:0;
    }
    QString indexText(int index) const{
        auto d=shapes.value(ref);
        return d.cols>0?QString("[%1][%2]").arg(index/d.cols).arg(index%d.cols):QString("[%1]").arg(index);
    }
    void readNames(QJsonObject now){
        QHash<QString,int> vars;
        auto slotsNow=now["stack"].toArray();
        for(QJsonValue v:slotsNow)if(v["type"]=="INT"){
            QString name=varName(v);int x=v["value"].toString().toInt();vars.insert(key(v),x);
            if(v["frameFp"]==now["fp"] && (name=="i" || name=="j" || name=="k"))cursors.insert(name,x);
        }
        for(QJsonValue v:slotsNow)if(v["arrayRef"].isDouble() && (v["role"]=="LOCAL" || v["role"]=="PARAM")){
            auto& shape=shapes[v["arrayRef"].toInt()];
            if(shape.name.isEmpty() || v["role"]=="LOCAL")shape.name=varName(v);
            if(vars.contains(key(v)+"$rows")){shape.rows=vars.value(key(v)+"$rows");shape.cols=vars.value(key(v)+"$cols");}
        }
    }
    void updatePage(){
        auto a=heap.value(ref);auto d=shapes.value(ref);
        int length=a["length"].toInt();
        int cols=d.cols>0?d.cols:widthCells;
        int rows=d.rows>=0?d.rows:int((qint64(length)+widthCells-1)/widthCells);
        int across=int((qint64(cols)+widthCells-1)/widthCells);
        int pages=int((qint64(rows)+heightCells-1)/heightCells*across);
        int access=a["access"].toInt(-1);
        QSignalBlocker block(page);
        page->setRange(1,qMax(1,pages));page->setSuffix(QString(" / %1").arg(qMax(1,pages)));
        page->setEnabled(pages>1);
        if(access>=0 && follow->isChecked())page->setValue((access/cols/heightCells)*across+access%cols/widthCells+1);
        info->setText(!length?"暂无元素":QString("%1   ·   %2   ·   %3")
            .arg(a["elementType"].toString(),d.rows>=0?QString("%1 × %2").arg(d.rows).arg(d.cols):QString("%1 个元素").arg(length),
                 access<0?"蓝色读取   橙色写入   绿色变化":(a["write"].toBool()?"写入 ":"读取 ")+indexText(access)+" = "+a["accessValue"].toString()));
        cells.clear();
        int row0=(page->value()-1)/across*heightCells,col0=(page->value()-1)%across*widthCells;
        for(int r=row0;r<qMin(rows,row0+heightCells);++r)
            for(int c=col0;c<qMin(cols,col0+widthCells);++c){
                int i=r*cols+c;
                if(i<length)cells.append({{},i,valueAt(a,i,frame),valueAt(previous.value(ref),i,frame-1)});
            }
        details->setText("点击元素查看完整值");
        for(auto cell:cells)if(cell.index==selected){
            QString change=cell.oldValue.isEmpty()||cell.oldValue==cell.value?"":cell.oldValue+" → ";
            details->setText(d.name+indexText(selected)+"   "+change+cell.value);
        }
        canvas->update();
    }
    void paintCells(){
        QPainter p(canvas);p.setRenderHint(QPainter::Antialiasing);
        p.fillRect(canvas->rect(),QColor("#f5f8fc"));
        if(cells.isEmpty()){
            p.setPen(QColor("#647892"));p.drawText(canvas->rect(),Qt::AlignCenter,"当前没有可展示的数组");return;
        }
        auto d=shapes.value(ref);
        int cols=d.cols>0?qMin(widthCells,d.cols-cells.first().index%d.cols):widthCells;
        int rows=(cells.size()+cols-1)/cols;
        if(rows==1)cols=int(cells.size());
        int w=(canvas->width()-12)/cols,h=qMin(122,(canvas->height()-12)/rows);
        bool bars=mode->currentIndex()==1;
        double low=0,high=0;
        for(auto cell:cells){auto x=number(cell.value);low=qMin(x,low);high=qMax(x,high);}
        double scale=qMax(1.,qMax(-low,high));
        auto axis=[&](double x){return 36+int((canvas->height()-92)*(high/scale-x/scale)/qMax(0.001,high/scale-low/scale));};
        for(int k=0;k<cells.size();++k){
            auto& cell=cells[k];int i=cell.index;
            bool changed=!cell.oldValue.isEmpty() && cell.oldValue!=cell.value;
            auto a=heap.value(ref);
            bool accessed=a["access"].toInt(-1)==i;
            QColor accent=accessed?(a["write"].toBool()?"#c76713":"#1264cf"):changed?"#008069":"#577491";
            QStringList indices;
            for(auto it=cursors.cbegin();it!=cursors.cend();++it){
                int target=d.cols>0?(it.key()=="i"?i/d.cols:i%d.cols):i;
                if(it.value()==target)indices<<it.key();
            }
            if(bars){
                int x=6+k*(canvas->width()-12)/cells.size(),end=6+(k+1)*(canvas->width()-12)/cells.size();
                cell.rect={x,6,end-x,canvas->height()-12};
                int zero=axis(0),y=axis(number(cell.value));
                p.fillRect(x,zero,end-x,1,QColor("#94aabe"));
                p.fillRect(x+2,qMin(zero,y),qMax(1,end-x-4),qMax(2,qAbs(y-zero)),accent);
                p.setPen(accent);
                if(end-x>=28){
                    p.drawText(QRect(x,number(cell.value)<0?y:y-24,end-x,23),Qt::AlignCenter,p.fontMetrics().elidedText(cell.value,Qt::ElideRight,end-x));
                    p.drawText(QRect(x,canvas->height()-43,end-x,22),Qt::AlignCenter,QString::number(i));
                }
            }else{
                cell.rect=QRect(8+k%cols*w,8+k/cols*h,w-5,h-5);
                auto box=cell.rect;
                p.setPen(QPen(accessed||changed?accent:QColor("#cfdae8"),accessed?2:1));
                p.setBrush(Qt::white);
                if(accessed||changed)p.setBrush(a["write"].toBool()&&accessed?QColor("#fff1d9"):changed?QColor("#dff6ee"):QColor("#e0eeff"));
                p.drawRoundedRect(box,6,6);
                p.setPen(accent);
                p.drawText(box.adjusted(0,4,0,0),Qt::AlignHCenter|Qt::AlignTop,p.fontMetrics().elidedText(indexText(i),Qt::ElideRight,box.width()-3));
                p.save();auto font=p.font();font.setBold(true);font.setPixelSize(16);p.setFont(font);
                p.setPen(QColor("#173654"));p.drawText(box,Qt::AlignCenter,p.fontMetrics().elidedText(cell.value,Qt::ElideRight,box.width()-5));p.restore();
            }
            if(i==selected){p.setPen(QPen(QColor("#6339b4"),2));p.setBrush(Qt::NoBrush);p.drawRoundedRect(cell.rect.adjusted(1,1,-1,-1),5,5);}
            if(!indices.isEmpty()){
                p.setPen(QColor("#6745a4"));p.drawText(cell.rect.adjusted(0,0,0,-3),Qt::AlignHCenter|Qt::AlignBottom,indices.join(","));
            }
        }
    }
    bool eventFilter(QObject *obj,QEvent *event) override{
        if(obj==canvas && event->type()==QEvent::Paint){paintCells();return true;}
        if(obj==canvas && event->type()==QEvent::MouseButtonPress){
            auto pos=static_cast<QMouseEvent*>(event)->position().toPoint();
            for(auto cell:cells)if(cell.rect.contains(pos)){selected=cell.index;updatePage();return true;}
        }
        return QWidget::eventFilter(obj,event);
    }
public:
    ArrayPanel(){
        auto layout=new QVBoxLayout(this);
        auto top=new QHBoxLayout;layout->addLayout(top);
        arrays->setSizePolicy(QSizePolicy::Ignored,QSizePolicy::Fixed);
        mode->addItems({"网格","柱状图"});top->addWidget(arrays,1);top->addWidget(mode);
        auto nav=new QHBoxLayout;layout->addLayout(nav);nav->addWidget(page);nav->addStretch();nav->addWidget(follow);
        follow->setChecked(true);page->setPrefix("页 ");
        canvas->setMinimumSize(258,278);canvas->installEventFilter(this);
        info->setWordWrap(true);details->setWordWrap(true);details->setTextInteractionFlags(Qt::TextSelectableByMouse);
        layout->addWidget(info);layout->addWidget(canvas,1);layout->addWidget(details);
        connect(arrays,&QComboBox::currentIndexChanged,this,[this]{
            ref=arrays->currentData().toInt();selected=-1;page->setValue(1);updatePage();
        });
        connect(mode,&QComboBox::currentIndexChanged,canvas,qOverload<>(&QWidget::update));
        connect(page,&QSpinBox::valueChanged,this,[this]{follow->setChecked(false);updatePage();});
        connect(follow,&QCheckBox::toggled,this,[this]{updatePage();});
    }
    void resetTrace(const QJsonArray& steps){
        shapes.clear();writes.clear();
        if(steps.isEmpty() || steps.first()["step"].toInt()==0){
            ref=selected=-1;QSignalBlocker guard(page);page->setValue(1);
        }
        for(int n=0;n<steps.size();++n){
            for(QJsonValue a:steps.at(n)["heap"].toArray())
                if(a["write"].toBool() && a["access"].toInt()>=64)
                    writes[a["ref"].toInt()][a["access"].toInt()].insert(n,a["accessValue"].toString());
            if(!steps.at(n)["heap"].toArray().isEmpty() && shapes.size()<steps.at(n)["heap"].toArray().size())
                readNames(steps.at(n).toObject());
        }
    }
    void showFrame(int n,QJsonObject now,QJsonObject prev){
        frame=n;previous.clear();heap.clear();cursors.clear();
        for(QJsonValue a:prev["heap"].toArray())previous.insert(a["ref"].toInt(),a.toObject());
        readNames(now);
        QSignalBlocker block(arrays);arrays->clear();
        for(QJsonValue a:now["heap"].toArray()){
            int id=a["ref"].toInt();heap.insert(id,a.toObject());
            arrays->addItem(QString("%1   #%2").arg(shapes.value(id).name).arg(id),id);
            if(follow->isChecked() && a["access"].isDouble())ref=id;
        }
        if(!heap.contains(ref))ref=arrays->count()?arrays->itemData(0).toInt():-1;
        arrays->setCurrentIndex(arrays->findData(ref));updatePage();
    }
    bool verify(int i,QString value,int columns)const{
        for(auto cell:cells)if(cell.index==i)return cell.value==value && shapes.value(ref).cols==columns;
        return false;
    }
    void bars(bool on){mode->setCurrentIndex(on?1:0);}
};

class CallDiagram : public QGraphicsView {
    struct Node {
        QGraphicsRectItem *box;
        QGraphicsSimpleTextItem *title,*detail;
        QString result;
        int begin,end,depth;
    };
    QList<Node> nodes;
    QGraphicsScene graph;
    int leaf=0,shown=-1;
    QPointF layoutNode(QTreeWidgetItem *item,int depth){
        QList<QPointF> children;
        for(int i=0;i<item->childCount();++i)children.append(layoutNode(item->child(i),depth+1));
        qreal x=children.isEmpty()?leaf++*110.0:(children.first().x()+children.last().x())/2;
        QPointF center(x,depth*90.);
        for(auto child:children){
            QPainterPath edge(center+QPointF(0,28));
            edge.lineTo(x,center.y()+45);edge.lineTo(child.x(),center.y()+45);edge.lineTo(child-QPointF(0,28));
            graph.addPath(edge,QPen(QColor("#9fb2ca"),1.5))->setZValue(-1);
        }
        auto box=graph.addRect(-49,-28,98,56);box->setPos(center);box->setCursor(Qt::PointingHandCursor);
        auto title=new QGraphicsSimpleTextItem(box);
        auto font=this->font();font.setBold(true);font.setPixelSize(16);title->setFont(font);
        title->setText(QFontMetrics(font).elidedText(item->text(0),Qt::ElideRight,90));
        title->setPos(-title->boundingRect().width()/2,-23);
        auto detail=new QGraphicsSimpleTextItem(box);
        font.setBold(false);font.setPixelSize(14);detail->setFont(font);
        int begin=item->data(0,Qt::UserRole).toInt();
        int end=item->data(1,Qt::UserRole).isValid()?item->data(1,Qt::UserRole).toInt():-1;
        box->setData(0,begin);box->setData(1,end);
        box->setToolTip(item->text(0)+"\n单击查看进入现场，Shift + 单击查看返回现场");
        nodes.append({box,title,detail,item->text(1),begin,end,depth});
        return center;
    }
    void mousePressEvent(QMouseEvent *e) override{
        auto item=itemAt(e->pos());
        if(item && e->button()==Qt::LeftButton){
            while(item->parentItem())item=item->parentItem();
            auto target=item->data(e->modifiers().testFlag(Qt::ShiftModifier)?1:0);
            if(target.isValid() && target.toInt()>=0 && seek)seek(target.toInt());
            return;
        }
        QGraphicsView::mousePressEvent(e);
    }
    void wheelEvent(QWheelEvent *e) override{
        if(e->modifiers().testFlag(Qt::ControlModifier))zoom(e->angleDelta().y()>0?1.15:1/1.15);
        else QGraphicsView::wheelEvent(e);
    }
public:
    std::function<void(int)> seek;
    CallDiagram(){
        setScene(&graph);setDragMode(ScrollHandDrag);setRenderHint(QPainter::Antialiasing);
        setBackgroundBrush(QColor("#f5f8fc"));setTransformationAnchor(AnchorUnderMouse);
    }
    void zoom(qreal factor){
        qreal current=transform().m11();qreal ratio=qBound(.12,current*factor,3.)/current;
        scale(ratio,ratio);
    }
    void fit(){
        if(!nodes.isEmpty()){fitInView(sceneRect(),Qt::KeepAspectRatio);if(transform().m11()>1.2)resetTransform();}
    }
    void focusCurrent(){
        if(nodes.isEmpty())return;
        resetTransform();centerOn(nodes[shown>=0?shown:int(nodes.size())-1].box);
    }
    void rebuild(QTreeWidget* tree){
        nodes.clear();graph.clear();leaf=0;shown=-1;
        for(int i=0;i<tree->topLevelItemCount();++i)layoutNode(tree->topLevelItem(i),0);
        setSceneRect(graph.itemsBoundingRect().adjusted(-20,-20,20,20));
    }
    void showFrame(int frame){
        int active=-1,depth=-1;
        for(int k=0;k<nodes.size();++k){
            auto& n=nodes[k];
            if(n.begin<=frame && (n.end<0 || frame<n.end) && n.depth>depth){active=k;depth=n.depth;}
        }
        for(int k=0;k<nodes.size();++k){
            auto& n=nodes[k];
            bool future=frame<n.begin,complete=n.end>=0&&frame>=n.end,focus=k==active;
            int state=future?1:complete?2:focus?3:4;
            if(n.box->data(2).toInt()==state)continue;
            n.box->setData(2,state);
            QColor fill=future?"#f1f4f8":complete?"#ddf5ec":focus?"#1956a1":"#fff0d3";
            QColor stroke=future?"#c7d3df":complete?"#3e9d82":focus?"#154780":"#ce8933";
            QColor ink=focus?"#ffffff":future?"#8192a8":"#173652";
            n.box->setBrush(fill);n.box->setPen(QPen(stroke,focus?2:1));
            n.title->setBrush(ink);n.detail->setBrush(ink);
            QString label=future?"尚未进入":complete?(n.result.isEmpty()?"已离开":"返回 "+n.result):focus?"当前调用":"等待返回";
            n.detail->setText(QFontMetrics(n.detail->font()).elidedText(label,Qt::ElideRight,90));
            n.detail->setPos(-n.detail->boundingRect().width()/2,2);
        }
        if(active>=0 && active!=shown && isVisible())ensureVisible(nodes[active].box,18,18);
        shown=active;
    }
    int count()const{return int(nodes.size());}
    bool testJump(QString name){
        for(auto& n:nodes)if(n.title->text()==name && n.end>=0){
            centerOn(n.box);
            auto point=mapFromScene(n.box->scenePos());
            QMouseEvent enter(QEvent::MouseButtonPress,point,point,Qt::LeftButton,Qt::LeftButton,Qt::NoModifier);
            mousePressEvent(&enter);
            if(shown<0 || nodes[shown].box!=n.box)return false;
            point=mapFromScene(n.box->scenePos());
            QMouseEvent leave(QEvent::MouseButtonPress,point,point,Qt::LeftButton,Qt::LeftButton,Qt::ShiftModifier);
            mousePressEvent(&leave);
            return shown>=0 && nodes[shown].box!=n.box;
        }
        return false;
    }
    bool hasResult(QString title,QString result)const{
        for(auto& n:nodes)if(n.title->text()==title && n.result==result && n.end>n.begin)return true;
        return false;
    }
};
